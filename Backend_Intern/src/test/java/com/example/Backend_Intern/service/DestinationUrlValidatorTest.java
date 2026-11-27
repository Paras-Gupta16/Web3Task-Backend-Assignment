package com.example.Backend_Intern.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;

class DestinationUrlValidatorTest {
    private final DestinationUrlValidator validator = new DestinationUrlValidator();

    @Test
    void rejectsLoopbackPrivateAndLinkLocalDestinations() {
        assertThrows(IllegalArgumentException.class, () -> validator.validate("http://127.0.0.1/hook"));
        assertThrows(IllegalArgumentException.class, () -> validator.validate("http://10.0.0.1/hook"));
        assertThrows(IllegalArgumentException.class, () -> validator.validate("http://169.254.169.254/latest"));
        assertThrows(IllegalArgumentException.class, () -> validator.validate("http://[::1]/hook"));
        assertThrows(IllegalArgumentException.class, () -> validator.validate("http://[::7f00:1]/hook"));
    }

    @Test
    void rejectsCredentialsAndNonHttpSchemes() {
        assertThrows(IllegalArgumentException.class,
                () -> validator.validate("https://user:password@example.com/hook"));
        assertThrows(IllegalArgumentException.class,
                () -> validator.validate("ftp://example.com/hook"));
    }
}
