package br.com.fasttique;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class FastTiqueApplication {

    public static void main(String[] args) {
        SpringApplication.run(FastTiqueApplication.class, args);
    }
}
