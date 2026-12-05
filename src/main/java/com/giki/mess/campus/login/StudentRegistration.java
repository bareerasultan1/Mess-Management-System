package com.giki.mess.campus.login;

import com.mess.domain.Role;
import com.mess.exception.ValidationException;
import com.mess.service.AuthService;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@Profile("integrated")
class StudentRegistration {
    private final AuthService accounts;

    StudentRegistration(AuthService accounts) {
        this.accounts = accounts;
    }

    record Registration(String fullName, String username, String password, String confirmPassword) {}

    @PostMapping("/api/register")
    @ResponseStatus(HttpStatus.CREATED)
    void register(@RequestBody Registration registration) {
        if (registration.password() == null || !registration.password().equals(registration.confirmPassword())) {
            throw new ValidationException("Passwords must match.");
        }
        if (registration.password().length() > 128) {
            throw new ValidationException("Use a password with 8 to 128 characters.");
        }
        accounts.register(registration.username(), registration.fullName(), registration.password(), Role.STUDENT, null);
    }
}
