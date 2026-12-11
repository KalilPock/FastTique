package br.com.fasttique.common.config;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CorsConfigTest {

    @Test
    void trimsEntriesAndStripsTrailingSlashes() {
        List<String> origins = CorsConfig.normalizeOrigins(
                " https://app.fasttique.com/ , https://admin.fasttique.com// ");

        assertEquals(List.of("https://app.fasttique.com", "https://admin.fasttique.com"), origins);
    }

    @Test
    void dropsBlankEntriesAndDuplicates() {
        List<String> origins = CorsConfig.normalizeOrigins(
                "https://app.fasttique.com, ,https://app.fasttique.com/,,");

        assertEquals(List.of("https://app.fasttique.com"), origins);
    }

    @Test
    void keepsOriginsWithoutTrailingSlashesUntouched() {
        List<String> origins = CorsConfig.normalizeOrigins("http://localhost:4321");

        assertEquals(List.of("http://localhost:4321"), origins);
    }
}
