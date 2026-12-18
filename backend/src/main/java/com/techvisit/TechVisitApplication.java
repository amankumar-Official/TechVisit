package com.techvisit;

import com.techvisit.config.TechVisitProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@EnableConfigurationProperties(TechVisitProperties.class)
public class TechVisitApplication {

    public static void main(String[] args) {
        SpringApplication.run(TechVisitApplication.class, args);
    }
}
