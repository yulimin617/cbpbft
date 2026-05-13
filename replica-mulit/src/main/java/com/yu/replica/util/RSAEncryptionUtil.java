package com.yu.replica.util;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import java.security.*;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

/**
 * 非对称加密工具类 - 使用RSA算法
 * 提供密钥对生成、私钥加密、公钥解密功能
 */
@Slf4j
@Component
public class RSAEncryptionUtil {

    private static final String ALGORITHM = "RSA";
    private static final String TRANSFORMATION = "RSA/ECB/PKCS1Padding";
    private static final int KEY_SIZE = 2048;

    private KeyPair keyPair;

    /**
     * 初始化方法 - 生成RSA公私钥对
     */
    public void initialize() {
        try {
            KeyPairGenerator keyPairGenerator = KeyPairGenerator.getInstance(ALGORITHM);
            keyPairGenerator.initialize(KEY_SIZE);
            this.keyPair = keyPairGenerator.generateKeyPair();
            log.info("RSA密钥对生成成功");
        } catch (NoSuchAlgorithmException e) {
            log.error("生成RSA密钥对失败", e);
        }
    }

    /**
     * 使用私钥加密消息
     * @param message 待加密的消息
     * @return 加密后的Base64编码字符串
     */
    public String encryptWithPrivateKey(String message) {
        if (keyPair == null) {
            log.error("请先调用initialize()方法生成密钥对");
            return "请先调用initialize()方法生成密钥对";
        }

        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, keyPair.getPrivate());
            byte[] encryptedBytes = cipher.doFinal(message.getBytes("UTF-8"));
            return Base64.getEncoder().encodeToString(encryptedBytes);
        } catch (Exception e) {
            log.error("私钥加密失败", e);
            return "加密失败";
        }
    }

    /**
     * 使用公钥解密消息
     * @param encryptedMessage 已加密的Base64编码消息
     * @return 解密后的原始消息
     */
    public String decryptWithPublicKey(String encryptedMessage) {
        if (keyPair == null) {
            log.error("请先生成密钥对");
            return "请先生成密钥对";
        }

        try {
            byte[] encryptedBytes = Base64.getDecoder().decode(encryptedMessage);
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, keyPair.getPublic());
            byte[] decryptedBytes = cipher.doFinal(encryptedBytes);
            return new String(decryptedBytes, "UTF-8");
        } catch (Exception e) {
            log.error("公钥解密失败", e);
            return "解密失败";
        }
    }

    /**
     * 获取公钥(Base64编码)
     * @return Base64编码的公钥字符串
     */
    public String getPublicKey() {
        if (keyPair == null) {
            throw new IllegalStateException("请先调用initialize()方法生成密钥对");
        }
        return Base64.getEncoder().encodeToString(keyPair.getPublic().getEncoded());
    }

    /**
     * 获取私钥(Base64编码)
     * @return Base64编码的私钥字符串
     */
    public String getPrivateKey() {
        if (keyPair == null) {
            throw new IllegalStateException("请先调用initialize()方法生成密钥对");
        }
        return Base64.getEncoder().encodeToString(keyPair.getPrivate().getEncoded());
    }

    /**
     * 从Base64编码的私钥字符串创建KeyPair
     * @param privateKeyStr Base64编码的私钥字符串
     */
    public void loadPrivateKey(String privateKeyStr) {
        try {
            byte[] keyBytes = Base64.getDecoder().decode(privateKeyStr);
            PKCS8EncodedKeySpec spec = new PKCS8EncodedKeySpec(keyBytes);
            KeyFactory keyFactory = KeyFactory.getInstance(ALGORITHM);
            PrivateKey privateKey = keyFactory.generatePrivate(spec);

            // 重新生成KeyPair，这里我们只设置私钥，公钥需要单独加载或重新生成
            // 如果需要完整的KeyPair，可能需要同时提供公钥
            if (keyPair != null) {
                // 保留现有的公钥
                this.keyPair = new KeyPair(keyPair.getPublic(), privateKey);
            } else {
                // 如果没有公钥，需要单独加载或重新生成
                log.warn("只加载了私钥，公钥未设置");
            }
        } catch (Exception e) {
            log.error("加载私钥失败", e);
            throw new RuntimeException("加载私钥失败", e);
        }
    }

    /**
     * 从Base64编码的公钥字符串创建KeyPair
     * @param publicKeyStr Base64编码的公钥字符串
     */
    public void loadPublicKey(String publicKeyStr) {
        try {
            byte[] keyBytes = Base64.getDecoder().decode(publicKeyStr);
            X509EncodedKeySpec spec = new X509EncodedKeySpec(keyBytes);
            KeyFactory keyFactory = KeyFactory.getInstance(ALGORITHM);
            PublicKey publicKey = keyFactory.generatePublic(spec);

            if (keyPair != null) {
                // 保留现有的私钥
                this.keyPair = new KeyPair(publicKey, keyPair.getPrivate());
            } else {
                // 如果没有私钥，创建只有公钥的KeyPair（仅用于解密）
                log.warn("只设置了公钥，私钥未设置");
            }
        } catch (Exception e) {
            log.error("加载公钥失败", e);
            throw new RuntimeException("加载公钥失败", e);
        }
    }

    /**
     * 使用指定的私钥加密消息
     * @param message 待加密的消息
     * @param privateKeyStr Base64编码的私钥字符串
     * @return 加密后的Base64编码字符串
     */
    public static String encryptWithPrivateKey(String message, String privateKeyStr) {
        try {
            byte[] keyBytes = Base64.getDecoder().decode(privateKeyStr);
            PKCS8EncodedKeySpec spec = new PKCS8EncodedKeySpec(keyBytes);
            KeyFactory keyFactory = KeyFactory.getInstance(ALGORITHM);
            PrivateKey privateKey = keyFactory.generatePrivate(spec);

            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, privateKey);
            byte[] encryptedBytes = cipher.doFinal(message.getBytes("UTF-8"));
            return Base64.getEncoder().encodeToString(encryptedBytes);
        } catch (Exception e) {
            log.error("使用指定私钥加密失败", e);
            throw new RuntimeException("私钥加密失败", e);
        }
    }

    /**
     * 使用指定的公钥解密消息
     * @param encryptedMessage 已加密的Base64编码消息
     * @param publicKeyStr Base64编码的公钥字符串
     * @return 解密后的原始消息
     */
    public static String decryptWithPublicKey(String encryptedMessage, String publicKeyStr) {
        try {
            byte[] encryptedBytes = Base64.getDecoder().decode(encryptedMessage);
            byte[] keyBytes = Base64.getDecoder().decode(publicKeyStr);
            X509EncodedKeySpec spec = new X509EncodedKeySpec(keyBytes);
            KeyFactory keyFactory = KeyFactory.getInstance(ALGORITHM);
            PublicKey publicKey = keyFactory.generatePublic(spec);

            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, publicKey);
            byte[] decryptedBytes = cipher.doFinal(encryptedBytes);
            return new String(decryptedBytes, "UTF-8");
        } catch (Exception e) {
            log.error("使用指定公钥解密失败", e);
            throw new RuntimeException("公钥解密失败", e);
        }
    }

    /**
     * 使用私钥对消息进行数字签名
     * @param message 待签名的消息
     * @return 数字签名的Base64编码字符串
     */
    public String signMessage(String message) {
        if (keyPair == null) {
            log.error("请先调用initialize()方法生成密钥对");
            return "请先调用initialize()方法生成密钥对";
        }

        try {
            Signature signature = Signature.getInstance("SHA256withRSA");
            signature.initSign(keyPair.getPrivate());
            signature.update(message.getBytes("UTF-8"));
            byte[] signatureBytes = signature.sign();
            return Base64.getEncoder().encodeToString(signatureBytes);
        } catch (Exception e) {
            log.error("消息签名失败", e);
            return "签名失败";
        }
    }

    /**
     * 使用公钥验证数字签名
     * @param message 原始消息
     * @param signatureStr Base64编码的数字签名
     * @return 验证结果，true表示签名有效，false表示签名无效
     */
    public boolean verifySignature(String message, String signatureStr) {
        if (keyPair == null) {
            log.error("请先调用initialize()方法生成密钥对");
            return false;
        }

        try {
            byte[] signatureBytes = Base64.getDecoder().decode(signatureStr);
            Signature signature = Signature.getInstance("SHA256withRSA");
            signature.initVerify(keyPair.getPublic());
            signature.update(message.getBytes("UTF-8"));
            return signature.verify(signatureBytes);
        } catch (Exception e) {
            log.error("签名验证失败", e);
            return false;
        }
    }

    /**
     * 使用指定的私钥对消息进行数字签名
     * @param message 待签名的消息
     * @param privateKeyStr Base64编码的私钥字符串
     * @return 数字签名的Base64编码字符串
     */
    public String signMessage(String message, String privateKeyStr) {
        try {
            byte[] keyBytes = Base64.getDecoder().decode(privateKeyStr);
            PKCS8EncodedKeySpec spec = new PKCS8EncodedKeySpec(keyBytes);
            KeyFactory keyFactory = KeyFactory.getInstance(ALGORITHM);
            PrivateKey privateKey = keyFactory.generatePrivate(spec);

            Signature signature = Signature.getInstance("SHA256withRSA");
            signature.initSign(privateKey);
            signature.update(message.getBytes("UTF-8"));
            byte[] signatureBytes = signature.sign();
            return Base64.getEncoder().encodeToString(signatureBytes);
        } catch (Exception e) {
            log.error("使用指定私钥进行签名失败", e);
            throw new RuntimeException("签名失败", e);
        }
    }

    /**
     * 使用指定的公钥验证数字签名
     * @param message 原始消息
     * @param signatureStr Base64编码的数字签名
     * @param publicKeyStr Base64编码的公钥字符串
     * @return 验证结果，true表示签名有效，false表示签名无效
     */
    public boolean verifySignature(String message, String signatureStr, String publicKeyStr) {
        try {
            byte[] signatureBytes = Base64.getDecoder().decode(signatureStr);
            byte[] keyBytes = Base64.getDecoder().decode(publicKeyStr);
            X509EncodedKeySpec spec = new X509EncodedKeySpec(keyBytes);
            KeyFactory keyFactory = KeyFactory.getInstance(ALGORITHM);
            PublicKey publicKey = keyFactory.generatePublic(spec);

            Signature signature = Signature.getInstance("SHA256withRSA");
            signature.initVerify(publicKey);
            signature.update(message.getBytes("UTF-8"));
            return signature.verify(signatureBytes);
        } catch (Exception e) {
            log.error("使用指定公钥验证签名失败", e);
            return false;
        }
    }
}
