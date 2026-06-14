package com.iyzipay;

import com.iyzipay.exception.HttpClientException;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import javax.xml.bind.DatatypeConverter;
import java.io.UnsupportedEncodingException;
import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.NoSuchAlgorithmException;

public final class IyziAuthV2Generator {

    private static final ThreadLocal<Mac> HMAC_MAC_CACHE = new ThreadLocal<Mac>() {
        @Override
        protected Mac initialValue() {
            try {
                return Mac.getInstance("HmacSHA256");
            } catch (NoSuchAlgorithmException e) {
                throw new HttpClientException("HMAC couldn't be initialized", e);
            }
        }
    };

    private IyziAuthV2Generator() {
    }

    public static String generateAuthContent(String path, String apiKey, String secretKey, String randomString, Object request) {
        try {
            String input = "apiKey:" + apiKey + "&randomKey:" + randomString + "&signature:" + getHmacSHA256Signature(path, secretKey, randomString, request);
            return DatatypeConverter.printBase64Binary(input.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new HttpClientException("Authentication content couldn't be generated", e);
        }
    }

    private static String getHmacSHA256Signature(String path, String secretKey, String randomString, Object request) {
        try {
            String dataToSign = randomString + getPayload(path, request);
            Mac mac = HMAC_MAC_CACHE.get();
            mac.init(new SecretKeySpec(secretKey.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return DatatypeConverter.printHexBinary(mac.doFinal(dataToSign.getBytes(StandardCharsets.UTF_8))).toLowerCase();
        } catch (InvalidKeyException e) {
            throw new HttpClientException("Authentication content couldn't be generated", e);
        }
    }

    private static String getPayload(String path, Object request) {
        return request == null ? path : path + GsonProvider.toJson(request);
    }
}
