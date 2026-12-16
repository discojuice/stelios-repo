package com.example.demo;

import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.mockito.MockedStatic;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mockStatic;

class DemoApplicationTest {
    @Test
    void mainDelegatesStartupToSpringApplication() {
        try (MockedStatic<SpringApplication> spring = mockStatic(SpringApplication.class)) {
            DemoApplication.main(new String[]{"--spring.main.web-application-type=none"});
            spring.verify(() -> SpringApplication.run(DemoApplication.class,
                    new String[]{"--spring.main.web-application-type=none"}));
        }
    }
}
