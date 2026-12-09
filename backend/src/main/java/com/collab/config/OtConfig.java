package com.collab.config;

import com.collab.ot.OperationalTransformation;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Registers the pure OT engine with the application context.
 *
 * <p>{@link OperationalTransformation} deliberately has no Spring imports so it
 * can be unit-tested in isolation; this configuration is the only place that
 * connects it to dependency injection.</p>
 */
@Configuration
public class OtConfig {

    @Bean
    public OperationalTransformation operationalTransformation() {
        return new OperationalTransformation();
    }
}
