package com.yourowncrm.config;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

@Component
public class ProductionConfigurationGuard implements ApplicationRunner {
    private final Environment environment;

    public ProductionConfigurationGuard(Environment environment) {
        this.environment = environment;
    }

    @Override
    public void run(ApplicationArguments args) {
        boolean cloudRun = System.getenv("K_SERVICE") != null;
        boolean productionDeployment = cloudRun || "production".equalsIgnoreCase(System.getenv("APP_ENV"));
        boolean prod = environment.acceptsProfiles(org.springframework.core.env.Profiles.of("prod"));
        if (productionDeployment && !prod) {
            throw new IllegalStateException("Cloud Run deployment must activate the Spring 'prod' profile.");
        }
        if (!prod) return;

        requireEnv("APP_JWT_SECRET", 32);
        requireEnv("APP_KMS_KEY_NAME", 1);
        String provider = requireEnv("APP_PAYMENT_PROVIDER", 1).toLowerCase(java.util.Locale.ROOT);
        if (java.util.Set.of("noop", "none", "test").contains(provider)) {
            throw new IllegalStateException("APP_PAYMENT_PROVIDER must select a real payment provider in production.");
        }
        requireEnv("SPRING_DATASOURCE_URL", 1);
        requireEnv("SPRING_DATASOURCE_USERNAME", 1);
        requireEnv("SPRING_DATASOURCE_PASSWORD", 1);
        requireEnv("APP_SUBSCRIPTION_PLAN_STARTER", 1);
        requireEnv("APP_SUBSCRIPTION_PLAN_GROWTH", 1);
        requireEnv("APP_SUBSCRIPTION_PLAN_PRO", 1);
    }

    private String requireEnv(String name, int minLength) {
        String value = System.getenv(name);
        if (value == null || value.trim().length() < minLength) {
            throw new IllegalStateException("Required production environment variable is missing or invalid: " + name);
        }
        return value.trim();
    }
}
