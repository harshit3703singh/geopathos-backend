package com.geopathos;

import com.geopathos.config.GeoPathosProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
@EnableConfigurationProperties(GeoPathosProperties.class)
public class GeoPathosApplication {

    public static void main(String[] args) {
        SpringApplication.run(GeoPathosApplication.class, args);
    }
}
