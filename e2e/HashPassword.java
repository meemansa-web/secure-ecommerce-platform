import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

/**
 * Generates a BCrypt hash from the E2E_ADMIN_PASS environment variable
 * for seeding a synthetic E2E administrator account inside isolated tests.
 */
public class HashPassword {
    public static void main(String[] args) {
        String raw = System.getenv("E2E_ADMIN_PASS");
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("E2E_ADMIN_PASS environment variable is required");
        }
        System.out.println(new BCryptPasswordEncoder(10).encode(raw));
    }
}
