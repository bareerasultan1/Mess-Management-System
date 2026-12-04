package com.giki.mess.campus.login;

import com.mess.domain.Role;
import com.mess.exception.AuthenticationException;
import com.mess.exception.ValidationException;
import com.mess.repository.jdbc.JdbcUserRepository;
import com.mess.service.AuthService;
import com.mess.service.PasswordHasher;
import java.security.Principal;
import java.time.Clock;
import java.util.List;
import javax.sql.DataSource;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.web.authentication.rememberme.JdbcTokenRepositoryImpl;
import org.springframework.security.web.authentication.rememberme.PersistentTokenRepository;

@Configuration(proxyBeanMethods = false)
@Profile("integrated")
class IntegratedAccounts {
    private record DemoAccount(String username, String name, Role role, String credential) {}

    @Bean AuthService attendanceAccounts(DataSource source) {
        return new AuthService(new JdbcUserRepository(source::getConnection), new PasswordHasher());
    }

    @Bean UserDetailsService rememberedAccounts(DataSource source) {
        var users = new JdbcUserRepository(source::getConnection);
        return username -> users.findByUsername(username)
                .filter(com.mess.domain.User::isActive)
                .map(user -> org.springframework.security.core.userdetails.User.withUsername(user.getUsername())
                        .password(user.getPasswordHash()).roles(user.getRole().name()).build())
                .orElseThrow(() -> new UsernameNotFoundException("Account unavailable."));
    }

    @Bean PersistentTokenRepository rememberedTokens(DataSource source) {
        var tokens = new JdbcTokenRepositoryImpl();
        tokens.setDataSource(source);
        return tokens;
    }

    @Bean AuthenticationProvider sharedAuthentication(AuthService accounts, JdbcClient db) {
        return new AuthenticationProvider() {
            @Override public org.springframework.security.core.Authentication authenticate(
                    org.springframework.security.core.Authentication attempt) {
                try {
                    var user = accounts.login(attempt.getName(), attempt.getCredentials().toString());
                    if (attempt.getDetails() instanceof String portal && !user.getRole().name().equalsIgnoreCase(portal)) {
                        throw new BadCredentialsException("Use the sign-in screen for your account type.");
                    }
                    if (user.getRole() == Role.STUDENT) {
                        db.sql("insert into campus_student(id) values (?) on conflict do nothing")
                                .param(user.getUsername()).update();
                    }
                    db.sql("insert into campus_login_history(user_id,role) values (?,?)")
                            .params(user.getId(), user.getRole().name()).update();
                    return UsernamePasswordAuthenticationToken.authenticated(user.getUsername(), null,
                            AuthorityUtils.createAuthorityList("ROLE_" + user.getRole().name()));
                } catch (AuthenticationException | ValidationException rejected) {
                    throw new BadCredentialsException("Invalid username or password");
                }
            }

            @Override public boolean supports(Class<?> authentication) {
                return UsernamePasswordAuthenticationToken.class.isAssignableFrom(authentication);
            }
        };
    }

    @Bean @Profile("demo")
    ApplicationRunner seedIntegratedDemo(AuthService accounts, DataSource source, JdbcClient db,
            @Value("${MESS_DEMO_PASSWORD}") String password) {
        return args -> {
            var users = new JdbcUserRepository(source::getConnection);
            var demoAccounts = List.of(
                    new DemoAccount("student", "Demo Student", Role.STUDENT, "RFID:04A3B2C1"),
                    new DemoAccount("student2", "Demo Student Two", Role.STUDENT, "BIO:1023"),
                    new DemoAccount("staff", "Demo Staff", Role.STAFF, null),
                    new DemoAccount("admin", "Demo Administrator", Role.ADMIN, null));
            for (DemoAccount account : demoAccounts) {
                if (users.findByUsername(account.username()).isEmpty()) {
                    accounts.register(account.username(), account.name(), password, account.role(), account.credential());
                }
            }
            db.sql("""
                    insert into campus_billing_student(user_id,registration_number)
                    select id,case username when 'student' then '2026001' else '2026002' end
                    from users where username in ('student','student2') and role='STUDENT'
                    on conflict do nothing
                    """).update();
        };
    }
}

