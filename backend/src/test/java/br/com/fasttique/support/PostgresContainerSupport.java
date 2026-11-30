package br.com.fasttique.support;

import org.testcontainers.containers.PostgreSQLContainer;

/**
 * Shared PostgreSQL 16 container for integration tests.
 *
 * <p>The container is started lazily once per test JVM and reused across test
 * classes. Ryuk removes it when the JVM exits.</p>
 */
public abstract class PostgresContainerSupport {

    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine")
                    .withDatabaseName("fasttique_test")
                    .withUsername("fasttique")
                    .withPassword("fasttique")
                    .withReuse(true);

    static {
        if (!POSTGRES.isRunning()) {
            POSTGRES.start();
        }
    }

    protected static PostgreSQLContainer<?> postgres() {
        return POSTGRES;
    }

    protected static String jdbcUrl() {
        return POSTGRES.getJdbcUrl();
    }

    protected static String username() {
        return POSTGRES.getUsername();
    }

    protected static String password() {
        return POSTGRES.getPassword();
    }
}
