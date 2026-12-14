package com.agentreview.service;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
public class ReviewCredentialStore {
    private static final int NONCE_BYTES = 12;
    private final JdbcTemplate jdbc;
    private final SecretKeySpec encryptionKey;
    private final SecureRandom random = new SecureRandom();

    public ReviewCredentialStore(JdbcTemplate jdbc,
            @Value("${REVIEW_CREDENTIAL_SECRET:${app.jwt.secret}}") String secret)
            throws GeneralSecurityException {
        this.jdbc = jdbc;
        byte[] digest = MessageDigest.getInstance("SHA-256")
                .digest(("agentreview:model-credentials:" + secret).getBytes(StandardCharsets.UTF_8));
        this.encryptionKey = new SecretKeySpec(digest, "AES");
    }

    public List<String> providers(Long userId) {
        return jdbc.queryForList("SELECT provider FROM review_credential WHERE user_id = ?", String.class, userId);
    }

    public boolean contains(Long userId, String provider) {
        return providers(userId).contains(provider);
    }

    public String read(Long userId, String provider) {
        return jdbc.queryForList("""
                SELECT encrypted_key FROM review_credential WHERE user_id = ? AND provider = ?
                """, String.class, userId, provider).stream()
                .findFirst().map(value -> decrypt(userId, provider, value)).orElse(null);
    }

    public void save(Long userId, String provider, String apiKey) {
        String encrypted = encrypt(userId, provider, apiKey);
        jdbc.update("""
                INSERT INTO review_credential (user_id, provider, encrypted_key) VALUES (?, ?, ?)
                ON DUPLICATE KEY UPDATE encrypted_key = ?
                """, userId, provider, encrypted, encrypted);
    }

    public void remove(Long userId, String provider) {
        jdbc.update("DELETE FROM review_credential WHERE user_id = ? AND provider = ?", userId, provider);
    }

    private Cipher cipher(int mode, Long userId, String provider, byte[] nonce) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, encryptionKey, new GCMParameterSpec(128, nonce));
        cipher.updateAAD((userId + ":" + provider).getBytes(StandardCharsets.UTF_8));
        return cipher;
    }

    private String encrypt(Long userId, String provider, String apiKey) {
        byte[] nonce = new byte[NONCE_BYTES];
        random.nextBytes(nonce);
        try {
            byte[] encrypted = cipher(Cipher.ENCRYPT_MODE, userId, provider, nonce)
                    .doFinal(apiKey.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(ByteBuffer.allocate(nonce.length + encrypted.length)
                    .put(nonce).put(encrypted).array());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("无法加密模型 API Key", e);
        }
    }

    private String decrypt(Long userId, String provider, String value) {
        try {
            ByteBuffer data = ByteBuffer.wrap(Base64.getDecoder().decode(value));
            byte[] nonce = new byte[NONCE_BYTES];
            data.get(nonce);
            byte[] encrypted = new byte[data.remaining()];
            data.get(encrypted);
            return new String(cipher(Cipher.DECRYPT_MODE, userId, provider, nonce)
                    .doFinal(encrypted), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException | java.nio.BufferUnderflowException e) {
            throw new IllegalStateException("无法解密模型 API Key，请重新保存密钥", e);
        }
    }
}
