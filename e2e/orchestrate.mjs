import crypto from 'node:crypto';
import fs from 'node:fs';
import http from 'node:http';
import path from 'node:path';
import { execFileSync, spawn, spawnSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';

const e2eDir = path.dirname(fileURLToPath(import.meta.url));
const repoRoot = path.resolve(e2eDir, '..');
const distDir = path.join(e2eDir, 'dist');
const envFile = path.join(e2eDir, '.env.e2e');
const cpFile = path.join(e2eDir, 'cp.tmp.txt');

const MYSQL_PORT = process.env.DOCKER_MYSQL_PORT || '13307';
const BACKEND_PORT = process.env.DOCKER_BACKEND_PORT || '18085';
const FRONTEND_PORT = Number(process.env.E2E_FRONTEND_PORT || '15173');
const ADMIN_EMAIL = process.env.E2E_ADMIN_EMAIL || 'admin@nivora-e2e.local';
const ADMIN_PASS = process.env.E2E_ADMIN_PASS || `Admin!${crypto.randomBytes(8).toString('hex')}`;

const randB64 = () => crypto.randomBytes(32).toString('base64');
const randPass = () => crypto.randomBytes(18).toString('base64').replace(/[^a-zA-Z0-9]/g, 'A');

const dbUser = 'nivora_e2e_usr';
const dbPass = randPass();
const rootPass = randPass();
const jwtSec = randB64();
const otpSec = randB64();

const MIME = {
  '.html': 'text/html; charset=utf-8',
  '.js': 'application/javascript; charset=utf-8',
  '.css': 'text/css; charset=utf-8',
  '.json': 'application/json; charset=utf-8',
  '.png': 'image/png',
  '.jpg': 'image/jpeg',
  '.jpeg': 'image/jpeg',
  '.svg': 'image/svg+xml',
  '.ico': 'image/x-icon',
  '.webp': 'image/webp',
  '.woff2': 'font/woff2'
};

const mvnBin = process.platform === 'win32' ? 'mvn.cmd' : 'mvn';
const npxBin = process.platform === 'win32' ? 'npx.cmd' : 'npx';
const curlBin = process.platform === 'win32' ? 'curl.exe' : 'curl';
const javaSep = process.platform === 'win32' ? ';' : ':';

function runCmd(cmd, args, opts = {}) {
  const useShell = process.platform === 'win32' && /\.(cmd|bat)$/i.test(cmd);
  const safeArgs = useShell
    ? args.map((a) => (/[\s"]/g.test(a) ? `"${a.replace(/"/g, '\\"')}"` : a))
    : args;
  const res = spawnSync(cmd, safeArgs, {
    cwd: opts.cwd || repoRoot,
    env: opts.env || process.env,
    input: opts.input,
    encoding: 'utf8',
    shell: useShell
  });
  if (res.status !== 0 && !opts.ignoreError) {
    throw new Error(`Command failed (${res.status}): ${cmd} ${args.join(' ')}\n${res.stdout || ''}\n${res.stderr || ''}`);
  }
  return res;
}

async function waitForStatus(url, expectedStatus, attempts = 45, maxTimeSec = 5) {
  for (let i = 1; i <= attempts; i++) {
    const res = spawnSync(curlBin, ['-s', '-w', '\nHTTP_CODE:%{http_code}', '--max-time', String(maxTimeSec), url], { encoding: 'utf8' });
    const out = (res.stdout || '').trim();
    if (new RegExp(`HTTP_CODE:${expectedStatus}\\b`).test(out)) {
      return { attempt: i, status: expectedStatus, body: out };
    }
    await new Promise((r) => setTimeout(r, 2000));
  }
  return null;
}

let spaServer = null;
let composeUp = false;

async function main() {
  try {
    console.log('=== STEP 1: COMPILE EPHEMERAL BCRYPT HELPER ===');
    runCmd(mvnBin, ['-q', '-o', 'dependency:build-classpath', `-Dmdep.outputFile=${cpFile}`]);
    const cp = fs.readFileSync(cpFile, 'utf8').trim();
    runCmd('javac', ['-cp', cp, path.join(e2eDir, 'HashPassword.java')]);
    const adminHash = execFileSync('java', ['-cp', `${e2eDir}${javaSep}${cp}`, 'HashPassword'], {
      cwd: repoRoot,
      env: { ...process.env, E2E_ADMIN_PASS: ADMIN_PASS },
      encoding: 'utf8'
    }).trim();

    console.log('=== STEP 2: BUILD TEMPORARY FRONTEND BUNDLE ===');
    fs.rmSync(distDir, { recursive: true, force: true });
    runCmd(npxBin, ['vite', 'build', '--outDir', distDir], {
      cwd: path.join(repoRoot, 'frontend'),
      env: { ...process.env, VITE_API_BASE_URL: `http://127.0.0.1:${BACKEND_PORT}` }
    });

    console.log('=== STEP 3: START ISOLATED DOCKER COMPOSE STACK ===');
    const envLines = [
      'SPRING_PROFILES_ACTIVE=prod',
      `DOCKER_MYSQL_PORT=${MYSQL_PORT}`,
      `DOCKER_BACKEND_PORT=${BACKEND_PORT}`,
      'PORT=8080',
      'MYSQL_DATABASE=nivora_e2e',
      `MYSQL_ROOT_PASSWORD=${rootPass}`,
      `DB_USERNAME=${dbUser}`,
      `DB_PASSWORD=${dbPass}`,
      `JWT_SECRET=${jwtSec}`,
      'JWT_EXPIRATION=3600000',
      `OTP_SECRET=${otpSec}`,
      `FRONTEND_URL=http://127.0.0.1:${FRONTEND_PORT}`,
      `APP_FRONTEND_URL=http://127.0.0.1:${FRONTEND_PORT}`,
      'MAIL_HOST=127.0.0.1',
      'MAIL_PORT=1025',
      'MAIL_USERNAME=noreply@nivora-e2e.local',
      'MAIL_PASSWORD=DummyMailPassword123!',
      'MAIL_FROM=noreply@nivora-e2e.local',
      'MAIL_FROM_NAME=Nivora'
    ].join('\n') + '\n';
    fs.writeFileSync(envFile, envLines, 'utf8');

    runCmd('docker', ['compose', '--env-file', envFile, 'down', '-v', '--remove-orphans'], { ignoreError: true });
    runCmd('docker', ['build', '-t', 'secure-ecommerce-backend:latest', '.']);
    runCmd('docker', ['compose', '--env-file', envFile, 'up', '-d', '--no-build']);
    composeUp = true;

    const ready = await waitForStatus(`http://127.0.0.1:${BACKEND_PORT}/actuator/health/readiness`, 200, 45);
    if (!ready) {
      const logs = runCmd('docker', ['logs', 'nivora-backend-local', '--tail=80'], { ignoreError: true });
      throw new Error(`E2E backend failed readiness:\n${logs.stdout}\n${logs.stderr}`);
    }
    console.log(`E2E_BACKEND_READY_ATTEMPT=${ready.attempt} :: ${ready.body}`);

    console.log('=== STEP 4: SEED SYNTHETIC E2E ADMIN ACCOUNT ===');
    const seedSql = `INSERT INTO users (account_locaked, created_at, email, enabled, failed_login_attmeps, firstname, lastname, password, phone_number, role, token_version, updated_at, username) VALUES (b'0', NOW(), '${ADMIN_EMAIL}', b'1', 0, 'E2E', 'Admin', '${adminHash}', '9999900001', 'ADMIN', 0, NOW(), 'e2eadmin');\n`;
    runCmd('docker', ['exec', '-i', '-e', `MYSQL_PWD=${rootPass}`, 'nivora-mysql-local', 'mysql', '-h', '127.0.0.1', '-uroot', 'nivora_e2e'], { input: seedSql });

    console.log('=== STEP 5: START PRODUCTION-LIKE SPA SERVER ===');
    spaServer = http.createServer((req, res) => {
      const urlPath = (req.url || '/').split('?')[0];
      let safeRel = path.posix.normalize(urlPath).replace(/^(\.\.[/\\])+/, '');
      if (safeRel === '/' || safeRel === '\\') safeRel = '/index.html';
      let filePath = path.join(distDir, safeRel);
      if (!filePath.startsWith(distDir) || !fs.existsSync(filePath) || fs.statSync(filePath).isDirectory()) {
        filePath = path.join(distDir, 'index.html');
      }
      const ext = path.extname(filePath).toLowerCase();
      res.writeHead(200, { 'Content-Type': MIME[ext] || 'application/octet-stream' });
      fs.createReadStream(filePath).pipe(res);
    });
    await new Promise((resolve) => spaServer.listen(FRONTEND_PORT, '127.0.0.1', resolve));
    const spaResp = await fetch(`http://127.0.0.1:${FRONTEND_PORT}/`);
    console.log(`SPA_SERVER_PROBE=${spaResp.status}`);

    console.log('=== STEP 6: RUN 15-SCENARIO HEADLESS CHROME PLAYWRIGHT E2E ===');
    const e2eRes = await new Promise((resolve) => {
      let stdout = '';
      let stderr = '';
      const child = spawn('node', [path.join(e2eDir, 'run_e2e.mjs')], {
        cwd: e2eDir,
        env: {
          ...process.env,
          E2E_FRONTEND_URL: `http://127.0.0.1:${FRONTEND_PORT}`,
          E2E_BACKEND_URL: `http://127.0.0.1:${BACKEND_PORT}`,
          E2E_ADMIN_EMAIL: ADMIN_EMAIL,
          E2E_ADMIN_PASS: ADMIN_PASS
        }
      });
      child.stdout.on('data', (d) => { process.stdout.write(d); stdout += d; });
      child.stderr.on('data', (d) => { process.stderr.write(d); stderr += d; });
      child.on('close', (code) => resolve({ code, stdout, stderr }));
    });
    if (e2eRes.code !== 0) {
      throw new Error(`Playwright E2E exited with code ${e2eRes.code}`);
    }

    const custEmail = (e2eRes.stdout.match(/^E2E_CUSTOMER_EMAIL=(.+)$/m) || [])[1]?.trim() || '';
    const custPass = (e2eRes.stdout.match(/^E2E_CUSTOMER_PASS=(.+)$/m) || [])[1]?.trim() || '';

    console.log('=== STEP 7: GRACEFUL SHUTDOWN CAPTURE & BACKEND RESTART PERSISTENCE ===');
    runCmd('docker', ['compose', '--env-file', envFile, 'stop', '-t', '35', 'backend']);
    const stopInspect = runCmd('docker', ['inspect', 'nivora-backend-local', '--format', 'ExitCode={{.State.ExitCode}} Status={{.State.Status}}'], { ignoreError: true });
    console.log('STOP_CONTAINER_STATE:', (stopInspect.stdout || '').trim());
    const stopLogs = runCmd('docker', ['logs', 'nivora-backend-local', '--tail=25'], { ignoreError: true });
    const rawTail = (stopLogs.stdout + '\n' + stopLogs.stderr).trim();
    console.log('STOP_TAIL_RAW:\n' + rawTail);
    const stopLines = rawTail
      .split(/\r?\n/)
      .filter((l) => /Commencing graceful shutdown|Graceful shutdown complete|HikariPool-.*Shutdown/i.test(l));
    console.log('GRACEFUL_SHUTDOWN_LOGS:\n' + stopLines.join('\n'));
    if (stopLines.length === 0) {
      throw new Error('Expected graceful shutdown logs after stopping backend container');
    }

    runCmd('docker', ['compose', '--env-file', envFile, 'start', 'backend']);
    const restarted = await waitForStatus(`http://127.0.0.1:${BACKEND_PORT}/actuator/health/readiness`, 200, 35);
    if (!restarted) throw new Error('Backend did not recover after restart');
    console.log(`BACKEND_RESTART_READY=${restarted.attempt} :: ${restarted.body}`);

    console.log('=== STEP 8: DATABASE OUTAGE, RECOVERY & DB RESTART PERSISTENCE ===');
    runCmd('docker', ['compose', '--env-file', envFile, 'stop', '-t', '15', 'mysql']);
    const dbDown = await waitForStatus(`http://127.0.0.1:${BACKEND_PORT}/actuator/health/readiness`, 503, 3, 35);
    if (!dbDown) throw new Error('Expected /actuator/health/readiness to return 503 while MySQL is down');
    console.log(`DB_OUTAGE_READINESS=${dbDown.attempt} :: ${dbDown.body}`);

    runCmd('docker', ['compose', '--env-file', envFile, 'start', 'mysql']);
    const dbRecovered = await waitForStatus(`http://127.0.0.1:${BACKEND_PORT}/actuator/health/readiness`, 200, 40);
    if (!dbRecovered) throw new Error('Backend readiness did not recover to 200 after MySQL restart');
    console.log(`DB_RECOVERY_READINESS=${dbRecovered.attempt} :: ${dbRecovered.body}`);

    const mysqlCounts = runCmd('docker', [
      'exec', '-e', `MYSQL_PWD=${rootPass}`, 'nivora-mysql-local', 'mysql', '-h', '127.0.0.1', '-uroot', '-D', 'nivora_e2e',
      '-e', 'SELECT installed_rank, version, description, success FROM flyway_schema_history ORDER BY installed_rank; SELECT COUNT(*) AS user_count FROM users; SELECT COUNT(*) AS product_count FROM products; SELECT COUNT(*) AS order_count FROM orders;'
    ]);
    console.log(mysqlCounts.stdout);

    if (custEmail && custPass) {
      const loginResp = await fetch(`http://127.0.0.1:${BACKEND_PORT}/api/auth/login`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ email: custEmail, password: custPass })
      });
      const loginData = await loginResp.json();
      const jwt = loginData.accessToken;
      const ordResp = await fetch(`http://127.0.0.1:${BACKEND_PORT}/api/customer/orders`, {
        headers: { Authorization: `Bearer ${jwt}` }
      });
      const ordJson = await ordResp.json();
      console.log(`POST_DB_AND_BACKEND_RESTART_LOGIN_HTTP=${loginResp.status} ORDERS_HTTP=${ordResp.status} ORDER_COUNT=${Array.isArray(ordJson) ? ordJson.length : 0}`);
      if (loginResp.status !== 200 || ordResp.status !== 200 || !Array.isArray(ordJson) || ordJson.length < 1) {
        throw new Error('Post-restart persisted order check failed');
      }
    }
  } finally {
    console.log('=== CLEANUP ISOLATED E2E STACK ===');
    if (spaServer) {
      await new Promise((r) => spaServer.close(r));
    }
    if (composeUp && fs.existsSync(envFile)) {
      runCmd('docker', ['compose', '--env-file', envFile, 'down', '-v', '--remove-orphans'], { ignoreError: true });
    }
    fs.rmSync(envFile, { force: true });
    fs.rmSync(cpFile, { force: true });
    fs.rmSync(path.join(e2eDir, 'HashPassword.class'), { force: true });
    fs.rmSync(distDir, { recursive: true, force: true });
  }
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});
