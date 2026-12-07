package fr.charlesmassuard.mymovies_api.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Ensures PostgreSQL check constraints on enum ordinal columns stay in sync
 * when new enum values (e.g. Status.DROPPED) are added, since Hibernate
 * ddl-auto=update does not update existing CHECK constraints.
 */
@Component
public class SchemaMigrationRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(SchemaMigrationRunner.class);

    private final JdbcTemplate jdbcTemplate;

    public SchemaMigrationRunner(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void run(ApplicationArguments args) {
        updateStatusCheckConstraint("user_movie", "user_movie_user_movie_status_check", "user_movie_status");
        updateStatusCheckConstraint("user_serie", "user_serie_user_serie_status_check", "user_serie_status");
    }

    private void updateStatusCheckConstraint(String table, String constraint, String column) {
        try {
            jdbcTemplate.execute("ALTER TABLE " + table + " DROP CONSTRAINT IF EXISTS " + constraint);
            jdbcTemplate.execute(
                    "ALTER TABLE " + table + " ADD CONSTRAINT " + constraint + " CHECK (" + column + " BETWEEN 0 AND 3)"
            );
            log.info("Synchronized check constraint {} on table {}", constraint, table);
        } catch (Exception e) {
            log.warn("Could not update check constraint {} on {}: {}", constraint, table, e.getMessage());
        }
    }
}
