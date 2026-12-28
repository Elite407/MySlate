package com.olp;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

import java.util.TimeZone;

@SpringBootApplication
@EnableJpaRepositories(basePackages = "com.olp.repository")
public class OnlineLearningApplication {

    public static void main(String[] args) {
        // Many columns hold a time without a zone. Fixing the server to UTC, which the database connection then uses too,
        // means they never shift with the machine it runs on.
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        SpringApplication.run(OnlineLearningApplication.class, args);
    }
}
