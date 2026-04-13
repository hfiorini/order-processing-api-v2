package com.orders.config;

import io.r2dbc.spi.ConnectionFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;

/**
 * Initializes the database schema on startup.
 * R2DBC does not have ddl-auto like JPA, so we create the table manually.
 */
@Component
public class DatabaseInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DatabaseInitializer.class);

    private final DatabaseClient databaseClient;

    public DatabaseInitializer(ConnectionFactory connectionFactory) {
        this.databaseClient = DatabaseClient.create(connectionFactory);
    }

    @Override
    public void run(ApplicationArguments args) {
        String createTable = """
                CREATE TABLE IF NOT EXISTS customer_orders (
                    order_id         VARCHAR(255) PRIMARY KEY,
                    customer_id      VARCHAR(255) NOT NULL,
                    order_amount     DOUBLE PRECISION NOT NULL,
                    calculated_total DOUBLE PRECISION NOT NULL,
                    order_items_json TEXT,
                    status           VARCHAR(50) NOT NULL,
                    processed_at     TIMESTAMP,
                    processing_time_ms BIGINT,
                    processed_by_thread VARCHAR(255),
                    version          BIGINT DEFAULT 0
                )
                """;

        String idxCustomer = "CREATE INDEX IF NOT EXISTS idx_customer_id ON customer_orders (customer_id)";
        String idxStatus = "CREATE INDEX IF NOT EXISTS idx_status ON customer_orders (status)";
        String idxProcessed = "CREATE INDEX IF NOT EXISTS idx_processed_at ON customer_orders (processed_at)";

        databaseClient.sql(createTable).then()
                .then(databaseClient.sql(idxCustomer).then())
                .then(databaseClient.sql(idxStatus).then())
                .then(databaseClient.sql(idxProcessed).then())
                .doOnSuccess(v -> log.info("Database schema initialized successfully"))
                .doOnError(e -> log.error("Failed to initialize database schema: {}", e.getMessage()))
                .subscribe();
    }
}
