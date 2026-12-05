package com.giki.mess.campus.login;

import com.mess.service.PasswordHasher;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@Profile("integrated")
class PasswordRecovery {
    private final JdbcClient db;
    private final SecureRandom random = new SecureRandom();
    private final PasswordHasher hasher = new PasswordHasher();

    PasswordRecovery(JdbcClient db) { this.db = db; }

    record Issue(String username) {}
    record Reset(String username, String code, String password, String confirmPassword) {}
    record Code(String code) {}

    @PostMapping("/api/admin/reset-codes")
    public Code issue(@RequestBody Issue request) {
        String username = request.username();
        if (username == null || username.isBlank()) throw new IllegalArgumentException("Enter a username.");
        byte[] bytes = new byte[24];
        random.nextBytes(bytes);
        String code = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        int updated = db.sql("""
                insert into campus_password_reset(user_id,token_hash,expires_at)
                select id,?,now()+interval '15 minutes' from users where username=? and active
                on conflict(user_id) do update set token_hash=excluded.token_hash,expires_at=excluded.expires_at
                """).params(digest(code),username.strip()).update();
        if (updated != 1) throw new IllegalArgumentException("No active account with that username.");
        return new Code(code);
    }

    @PostMapping("/api/reset-password")
    @Transactional
    public void reset(@RequestBody Reset request) {
        if (request.password() == null || request.password().length()<8 || request.password().length()>128
                || !request.password().equals(request.confirmPassword())) {
            throw new IllegalArgumentException("Enter matching passwords with 8 to 128 characters.");
        }
        if (request.username() == null || request.code() == null || !request.code().matches("[A-Za-z0-9_-]{32}")) {
            throw new IllegalArgumentException("The reset code is invalid or expired.");
        }
        String username = request.username().strip();
        db.sql("select id from users where username=? and active for update").param(username)
                .query(Long.class).optional().orElseThrow(() -> new IllegalArgumentException("The reset code is invalid or expired."));
        var account = db.sql("""
                delete from campus_password_reset r using users u
                where r.user_id=u.id and u.username=? and u.active and r.token_hash=? and r.expires_at>now()
                returning r.user_id
                """).params(username,digest(request.code())).query(Long.class).optional()
                .orElseThrow(() -> new IllegalArgumentException("The reset code is invalid or expired."));
        db.sql("update users set password_hash=? where id=?").params(hasher.hash(request.password()),account).update();
        db.sql("delete from persistent_logins where username=?").param(username).update();
    }

    record PasswordChange(String currentPassword, String password, String confirmPassword) {}
    private record ActiveAccount(long id, String passwordHash) {}

    @PostMapping("/api/account/password")
    @Transactional
    public void change(java.security.Principal principal, @RequestBody PasswordChange request) {
        if (request.password() == null || request.password().length()<8 || request.password().length()>128
                || !request.password().equals(request.confirmPassword())) {
            throw new IllegalArgumentException("Enter matching passwords with 8 to 128 characters.");
        }
        var account = db.sql("select id,password_hash from users where username=? and active for update")
                .param(principal.getName()).query(ActiveAccount.class).optional().orElseThrow();
        if (request.currentPassword() == null || request.currentPassword().length()>128
                || !hasher.verify(request.currentPassword(),account.passwordHash())) {
            throw new IllegalArgumentException("Current password is incorrect.");
        }
        db.sql("update users set password_hash=? where id=?").params(hasher.hash(request.password()),account.id()).update();
        db.sql("delete from campus_password_reset where user_id=?").param(account.id()).update();
        db.sql("delete from persistent_logins where username=?").param(principal.getName()).update();
    }

    private static String digest(String code) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(code.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
