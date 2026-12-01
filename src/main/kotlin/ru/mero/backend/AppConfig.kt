package ru.mero.backend

data class AppConfig(
    val port: Int = 8080,
    val databaseUrl: String = "jdbc:h2:file:./data/mero;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
    val databaseDriver: String = if (databaseUrl.startsWith("jdbc:postgresql:")) {
        "org.postgresql.Driver"
    } else {
        "org.h2.Driver"
    },
    val databaseUser: String = if (databaseDriver == "org.postgresql.Driver") "mero" else "sa",
    val databasePassword: String = "",
    val jwtSecret: String = "mero-local-development-secret-change-before-production",
    val jwtIssuer: String = "mero-api",
    val jwtAudience: String = "mero-mobile",
    val tokenTtlHours: Long = 168,
    val seedDemoAdmin: Boolean = true,
) {
    init {
        require(port in 1..65535) { "PORT must be between 1 and 65535" }
        require(tokenTtlHours > 0) { "TOKEN_TTL_HOURS must be positive" }
        require(jwtSecret.length >= 32) { "JWT_SECRET must contain at least 32 characters" }
    }

    companion object {
        fun fromEnvironment(env: Map<String, String> = System.getenv()): AppConfig {
            val databaseUrl = env["DATABASE_URL"]
                ?: "jdbc:h2:file:./data/mero;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE"
            val driver = env["DATABASE_DRIVER"]
                ?: if (databaseUrl.startsWith("jdbc:postgresql:")) "org.postgresql.Driver" else "org.h2.Driver"
            val environment = env["APP_ENV"] ?: "development"
            val secret = env["JWT_SECRET"]
                ?: "mero-local-development-secret-change-before-production"
            if (environment.equals("production", ignoreCase = true) && secret.startsWith("mero-local-development")) {
                error("JWT_SECRET must be explicitly configured in production")
            }
            return AppConfig(
                port = env["PORT"]?.toIntOrNull() ?: 8080,
                databaseUrl = databaseUrl,
                databaseDriver = driver,
                databaseUser = env["DATABASE_USER"] ?: if (driver == "org.postgresql.Driver") "mero" else "sa",
                databasePassword = env["DATABASE_PASSWORD"] ?: "",
                jwtSecret = secret,
                jwtIssuer = env["JWT_ISSUER"] ?: "mero-api",
                jwtAudience = env["JWT_AUDIENCE"] ?: "mero-mobile",
                tokenTtlHours = env["TOKEN_TTL_HOURS"]?.toLongOrNull() ?: 168,
                seedDemoAdmin = env["SEED_DEMO_ADMIN"]?.toBooleanStrictOrNull()
                    ?: !environment.equals("production", ignoreCase = true),
            )
        }
    }
}
