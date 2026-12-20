package com.sslx.aqas.utils;

import com.sslx.aqas.config.QWeatherConfig;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Base64;

@Slf4j
@Component
@RequiredArgsConstructor
public class QWeatherJwtUtils {

    private final QWeatherConfig config;
    private PrivateKey cachedPrivateKey;
    private long tokenExpireTime = 0;
    private String cachedToken;

    public synchronized String generateToken() {
        long now = System.currentTimeMillis();
        if (cachedToken != null && now < tokenExpireTime - 60000) {
            return cachedToken;
        }

        try {
            QWeatherConfig.JwtConfig jwtConfig = config.getJwt();
            
            PrivateKey privateKey = getPrivateKey(jwtConfig.getPrivateKeyPath());
            
            long iat = ZonedDateTime.now(ZoneOffset.UTC).toEpochSecond() - 30;
            long exp = iat + 900;
            
            String headerJson = String.format("{\"alg\":\"EdDSA\",\"kid\":\"%s\"}", jwtConfig.getKid());
            String payloadJson = String.format(
                "{\"iss\":\"%s\",\"sub\":\"%s\",\"iat\":%d,\"exp\":%d}",
                jwtConfig.getIss(), jwtConfig.getSub(), iat, exp
            );
            
            String headerEncoded = base64UrlEncode(headerJson.getBytes(StandardCharsets.UTF_8));
            String payloadEncoded = base64UrlEncode(payloadJson.getBytes(StandardCharsets.UTF_8));
            String data = headerEncoded + "." + payloadEncoded;
            
            Signature signer = Signature.getInstance("EdDSA");
            signer.initSign(privateKey);
            signer.update(data.getBytes(StandardCharsets.UTF_8));
            byte[] signature = signer.sign();
            String signatureEncoded = base64UrlEncode(signature);
            
            cachedToken = data + "." + signatureEncoded;
            tokenExpireTime = exp * 1000;
            
            return cachedToken;
        } catch (Exception e) {
            log.error("生成JWT Token失败", e);
            throw new RuntimeException("生成JWT Token失败", e);
        }
    }

    private PrivateKey getPrivateKey(String keyPath) throws Exception {
        if (cachedPrivateKey != null) {
            return cachedPrivateKey;
        }

        // 处理Windows路径
        String normalizedPath = keyPath.replace("\\", "/");
        log.info("读取私钥文件: {}", normalizedPath);
        
        String keyContent = new String(Files.readAllBytes(Paths.get(normalizedPath)), StandardCharsets.UTF_8);
        log.debug("私钥内容长度: {}", keyContent.length());
        
        keyContent = keyContent
            .replace("-----BEGIN PRIVATE KEY-----", "")
            .replace("-----END PRIVATE KEY-----", "")
            .replaceAll("\\s+", "");

        byte[] keyBytes = Base64.getDecoder().decode(keyContent);
        PKCS8EncodedKeySpec keySpec = new PKCS8EncodedKeySpec(keyBytes);
        
        try {
            KeyFactory keyFactory = KeyFactory.getInstance("EdDSA");
            cachedPrivateKey = keyFactory.generatePrivate(keySpec);
            log.info("EdDSA私钥加载成功");
        } catch (Exception e) {
            log.warn("EdDSA加载失败，尝试Ed25519: {}", e.getMessage());
            KeyFactory keyFactory = KeyFactory.getInstance("Ed25519");
            cachedPrivateKey = keyFactory.generatePrivate(keySpec);
            log.info("Ed25519私钥加载成功");
        }

        return cachedPrivateKey;
    }

    private String base64UrlEncode(byte[] data) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(data);
    }
}
