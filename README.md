# 🛒 Secure Multi-Tenant E-Commerce Platform

![Java](https://img.shields.io/badge/Java-21-orange) ![Spring Boot](https://img.shields.io/badge/Spring%20Boot-4.1.0-6DB33F) ![Spring Security](https://img.shields.io/badge/Spring%20Security-6DB33F) ![React](https://img.shields.io/badge/React-61DAFB) ![MySQL](https://img.shields.io/badge/MySQL-4479A1) ![JWT](https://img.shields.io/badge/Auth-JWT-black) ![Maven](https://img.shields.io/badge/Build-Maven-C71A36)

## 📖 Overview

A full-stack e-commerce project focused on secure authentication, role-based authorization and multi-tenant application design. The platform combines a Java Spring Boot backend with a React frontend and MySQL persistence.

The project demonstrates REST API development, security integration, relational database access and separation of frontend and backend responsibilities.

## ✨ Key Features

- JWT-based authentication and role-based access control.
- Multi-tenant e-commerce application design.
- RESTful backend built with Spring MVC.
- Database integration through Spring Data JPA.
- Request validation using Jakarta Bean Validation.
- Email integration through Spring Mail and Gmail SMTP.
- Separate frontend and backend modules.
- Maven-based dependency management and test support.

## 🛠️ Technology Stack

| Layer | Technologies |
| --- | --- |
| Frontend | React.js, JavaScript |
| Backend | Java 21, Spring Boot 4.1.0, Spring MVC |
| Security | Spring Security, JWT (JJWT 0.12.6) |
| Persistence | Spring Data JPA, MySQL |
| Validation | Spring Boot Validation |
| Email | Spring Mail, Gmail SMTP |
| Build | Maven, Maven Wrapper |
| Testing | Spring Boot JPA, MVC and validation test dependencies |
| Version control | Git, GitHub |

## 🏗️ System Architecture

The following diagram illustrates the high-level application design.

```mermaid
flowchart TD
    A[React Frontend] -->|HTTP / REST| B[Spring Security]
    B -->|JWT authentication and authorization| C[REST Controllers]
    C --> D[Business Logic]
    D --> E[Spring Data JPA]
    E --> F[(MySQL Database)]
    D --> G[Spring Mail]
    G --> H[Gmail SMTP]
```

## 🔐 Security Design

The authentication flow is based on JWT tokens. Clients authenticate with the backend and include the issued token in subsequent protected requests. Spring Security handles authentication and access decisions.

```http
Authorization: Bearer <access_token>
```

Role-based authorization restricts access according to user permissions. In a multi-tenant system, resource access must additionally be scoped to the appropriate tenant; role checks alone are not sufficient to enforce tenant isolation.

Keep database credentials, JWT signing secrets and SMTP credentials outside version control. Use HTTPS and strong signing secrets in deployed environments.

## 📁 Repository Structure

```text
secure-ecommerce-platform/
├── .mvn/wrapper/       # Maven Wrapper configuration
├── frontend/           # Frontend application
├── src/                # Backend source and resources
├── .env.example       # Example email configuration
├── .gitattributes
├── .gitignore
├── mvnw                # Maven Wrapper (Linux/macOS)
├── mvnw.cmd            # Maven Wrapper (Windows)
├── pom.xml             # Backend dependencies and build configuration
└── README.md
```

## 🚀 Getting Started

### Prerequisites

- JDK 21
- MySQL Server
- Node.js and npm
- Git
- A Gmail account with an app password, if email functionality is required

### 1. Clone the repository

```bash
git clone https://github.com/meemansa-web/secure-ecommerce-platform.git
cd secure-ecommerce-platform
```

### 2. Configure the database

Start MySQL and create a database matching the datasource configuration in `src/main/resources/`. Set the datasource URL, username and password to match your local MySQL instance. Configure any JWT settings required by the application before starting the backend.

### 3. Configure email credentials

Use `.env.example` as a reference for the following environment variables:

```dotenv
MAIL_USERNAME=your_gmail@gmail.com
MAIL_PASSWORD=your_16_digit_app_password
```

Export these variables in your environment or configure them in your IDE's run configuration. Do not commit actual credentials. Spring Boot does not automatically load arbitrary `.env` files unless explicitly configured to do so.

### 4. Run the backend

On Windows:

```powershell
.\mvnw.cmd spring-boot:run
```

On Linux or macOS:

```bash
./mvnw spring-boot:run
```

Spring Boot normally starts on `http://localhost:8080` unless a different port is configured.

### 5. Run the frontend

Open another terminal:

```bash
cd frontend
npm install
npm run dev
```

Use the URL printed by the frontend development server. If the development script is named differently, run `npm run` to see the available scripts. Ensure the frontend API base URL matches the backend address.

## 🧪 Build and Test

From the repository root on Windows:

```powershell
.\mvnw.cmd clean package
.\mvnw.cmd test
```

On Linux or macOS:

```bash
./mvnw clean package
./mvnw test
```

Configure any database or environment dependencies required by the tests before running them.

## 📌 Potential Future Enhancements

- Automated integration tests for authorization and tenant isolation.
- API documentation using OpenAPI / Swagger.
- Containerized deployment with Docker.
- CI/CD pipelines using GitHub Actions.
- Centralized logging and application monitoring.
- Rate limiting and additional security hardening.

## 🤝 Contributions

Suggestions and improvements are welcome. Open an issue to discuss a change or submit a pull request with a clear description.

## 👩‍💻 Author

**Meemansa Sakhla**

GitHub: [meemansa-web](https://github.com/meemansa-web)

---

If you find this project useful, consider giving the repository a ⭐.
