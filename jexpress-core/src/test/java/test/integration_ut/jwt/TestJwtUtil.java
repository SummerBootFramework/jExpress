/*
 * Copyright 2005-2026 Du Law Office - jExpress, The Summer Boot Framework Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     https://apache.org
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 */

package test.integration_ut.jwt;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.Jws;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.SignatureAlgorithm;
import org.bouncycastle.operator.OperatorCreationException;
import org.summerboot.jexpress.security.EncryptorUtil;
import org.summerboot.jexpress.security.token.jwt.JwtUtil;
import org.summerboot.jexpress.util.format.FormatterUtil;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;

import javax.crypto.SecretKey;
import java.io.File;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.Key;
import java.security.KeyPair;
import java.security.NoSuchAlgorithmException;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.spec.InvalidKeySpecException;
import java.util.Collection;
import java.util.Date;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertTrue;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class TestJwtUtil {

    public static final String EXPIRED_TOKEN_KEY = "123456789";
    public static final String EXPIRED_TOKEN = "eyJhbGciOiJIUzUxMiJ9.eyJqdGkiOiJpZDEiLCJpc3MiOiJpc3N1ZXIxIiwic3ViIjoiIGdyb3VwMSAsIGdyb3VwMiAsICIsImF1ZCI6ImFhYSIsImlhdCI6MTU5ODQ2NDI1NywiZXhwIjoxNTk4NDY0MzE3fQ.2KyelxXLQoodpcZuJOtn8IZbGlxMOI736IP40CrUgFQivFw2C2Kf_ZeUEMG2YxRpnp228y_rNT2IZEp6by_lDQ";
    public static final String NON_EXPIRE_TOLEN = "eyJhbGciOiJIUzUxMiJ9.eyJqdGkiOiJpZDEiLCJpc3MiOiJpc3N1ZXIxIiwic3ViIjoiIGdyb3VwMSAsIGdyb3VwMiAsICIsImF1ZCI6ImFhYSIsImlhdCI6MTU5ODQ2NDI1N30.F4wFH5T90rtB6rJYp4bJgBAsaeFfnn3gy2CjDpifW7TIsnoDAq45CN3mVLerg50xG5PITHTsY8S_QhpTwsYCmw";

    public static final String INVALID_TOLEN_head = "1eyJhbGciOiJIUzUxMiJ9.eyJqdGkiOiJpZDEiLCJpc3MiOiJpc3N1ZXIxIiwic3ViIjoiIGdyb3VwMSAsIGdyb3VwMiAsICIsImF1ZCI6ImFhYSIsImlhdCI6MTU5ODQ2NDI1N30.F4wFH5T90rtB6rJYp4bJgBAsaeFfnn3gy2CjDpifW7TIsnoDAq45CN3mVLerg50xG5PITHTsY8S_QhpTwsYCmw";
    public static final String INVALID_TOLEN_mid = "eyJhbGciOiJIUzUxMiJ9.eyJqdGkiOi22JpZDEiLCJpc3MiOiJpc3N1ZXIxIiwic3ViIjoiIGdyb3VwMSAsIGdyb3VwMiAsICIsImF1ZCI6ImFhYSIsImlhdCI6MTU5ODQ2NDI1N30.F4wFH5T90rtB6rJYp4bJgBAsaeFfnn3gy2CjDpifW7TIsnoDAq45CN3mVLerg50xG5PITHTsY8S_QhpTwsYCmw";
    public static final String INVALID_TOLEN_tail = "eyJhbGciOiJIUzUxMiJ9.eyJqdGkiOiJpZDEiLCJpc3MiOiJpc3N1ZXIxIiwic3ViIjoiIGdyb3VwMSAsIGdyb3VwMiAsICIsImF1ZCI6ImFhYSIsImlhdCI6MTU5ODQ2NDI1N30.F4wFH5T90rtB6rJYp4bJgBAsaeFfnn3gy2CjDpifW7TIsnoDAq45CN3mVLerg50xG5PITHTsY8S_QhpTwsYCmw2";

    static SignatureAlgorithm algorithm;
    //static String key;
    static Key key = Jwts.SIG.HS256.key().build();

    public TestJwtUtil() {
    }

    // TODO add test methods here.
    // The methods must be annotated with annotation @Test. For example:
    //
    // @Test
    // public void hello() {}
    @BeforeClass
    public static void setUpClass() throws Exception {
//        algorithm = SignatureAlgorithm.forName("HS512");//SignatureAlgorithm.HS512;
//        //algorithm = SignatureAlgorithm.RS256;
//        String _key = JwtUtil.buildSigningKey(algorithm);
//        //key = JwtUtil.parseSigningKey(_key, "SHA-2");
//        final byte[] secretBytes = key.getEncoded();
//        String _key2 = Base64.getEncoder().encodeToString(secretBytes);
//        System.out.println("is success generated root signing key - " + _key.equals(_key2));
//
//        _key = "wAnUD4pMdCqzQrbuKy/nHbW8gPwruT/VHVahbHQYECzpyYSWZPqxH30D1qOx2z77fHkGpN1zIW+Pz8yRchN+Mw==";
//        //key = JwtUtil.parseSigningKey(_key, "SHA-2");
    }

    @AfterClass
    public static void tearDownClass() throws Exception {
    }

    @BeforeMethod
    public void setUpMethod() throws Exception {
    }

    @AfterMethod
    public void tearDownMethod() throws Exception {
    }

    //    public static void main(String[] args) {
//        generateJWT(true);
//    }
//    public static void generateJWT(boolean isIPSUserOnly) {
//        String id = "mock-jti";
//        String issuer = "SummerBoot";
//        String subject, audience;
//        if (isIPSUserOnly) {
//            subject = "IPS_anonymous";
//            audience = "IPS_WRAgents, IPS_Supervisor";
//        } else {
//            subject = "johndoe";
//            audience = "SBS-AppAdmin, SBS-BatchAgent, OSCPortal-OSC Users, IPS_WRAgents, IPS_Supervisor";
//        }
//        int ttlSeconds = 0;
//        String _key = "Py+uktdmXN9ykH5tgg1lD7ntm9jIEiAoQxNWzrrdFD9gfN40seDGjqHBmB3DI7t6MH7R7ynpKgPkJg1D8s2RNA==";
//        Key key = JwtUtil.parseSigningKey(_key, "SHA-256");
//        String token = JwtUtil.createJWT_091(SignatureAlgorithm.HS256, key, id, issuer, subject, audience, ttlSeconds);
//        System.out.println("token1.org=" + token);
//        token = JwtUtil.createJWT_091(SignatureAlgorithm.HS256, key, id, issuer, subject, audience, ttlSeconds);
//        System.out.println("token1.dup=" + token);
//
//        id = "1";
//        issuer = "DuLawOffice#1";
//        subject = "changski_skb@yahoo.ca";
//        audience = "internalAuditor,admin,externalAuditor";
//        token = JwtUtil.createJWT_091(SignatureAlgorithm.HS256, key, id, issuer, subject, audience, ttlSeconds);
//        System.out.println("token2=" + token);
//    }
//    static String formatterPatternSwitch(Object o) {
//        return switch (o) {
//            case null ->
//                "null arg";
//            case Integer i ->
//                String.format("int %d", i);
//            case Long l ->
//                String.format("long %d", l);
//            case Double d ->
//                String.format("double %f", d);
//            case String s ->
//                String.format("String %s", s);+
//            default ->
//                o.keyToString();
//        };
//    }
    @Test
    public void testJwt_HS_RS_ES_PS() throws NoSuchAlgorithmException, InvalidKeySpecException, IOException, OperatorCreationException, GeneralSecurityException {
        File privateKeyFile = new File("src/test/resources/keys/private.pem");
        File publicKeyFile = new File("src/test/resources/keys/public.pem");
        String privateKeyPwd = "admin123";
        PrivateKey privateKey1 = EncryptorUtil.loadPrivateKey(privateKeyFile, privateKeyPwd.toCharArray());
        PublicKey publicKey1 = EncryptorUtil.loadPublicKey(EncryptorUtil.KeyFileType.PKCS12, publicKeyFile);
        doTestJWT(publicKey1, privateKey1);

        //1.1 HS256
//        Key publicKey = JwtUtil.parseSigningKey("wAnUD4pMdCqzQrbuKy/nHbW8gPwruT/VHVahbHQYECzpyYSWZPqxH30D1qOx2z77fHkGpN1zIW+Pz8yRchN+Mw==",
//                "SHA-256");
        SecretKey secretKey = Jwts.SIG.HS256.key().build();
        //Key privateKey = publicKey;
        String sk = EncryptorUtil.keyToString(secretKey);
        System.out.println("HS256.key=" + sk);
        Key privateKey = JwtUtil.parseSigningKey(sk);
        doTestJWT(secretKey, privateKey);//0.9.1
        //1.2 HS384
        secretKey = Jwts.SIG.HS384.key().build();
        sk = EncryptorUtil.keyToString(secretKey);
        System.out.println("HS384.key=" + sk);
        privateKey = JwtUtil.parseSigningKey(sk);
        doTestJWT(secretKey, privateKey);
        //1.3 HS512
        secretKey = Jwts.SIG.HS512.key().build();
        sk = EncryptorUtil.keyToString(secretKey);
        System.out.println("HS512.key=" + sk);
        privateKey = JwtUtil.parseSigningKey(sk);
        doTestJWT(secretKey, privateKey);

        //2.1 RSA 2048
        KeyPair k = EncryptorUtil.generateKeyPair("RSA", 2048);
        PublicKey publicKey = k.getPublic();
        privateKey = k.getPrivate();
        doTestJWT(publicKey, privateKey);

        //2.2 RSA 4096
        k = EncryptorUtil.generateKeyPair("RSA", 4096);
        publicKey = k.getPublic();
        privateKey = k.getPrivate();
        doTestJWT(publicKey, privateKey);

        //2.4 RSA from file
        String publicKeyContent = "-----BEGIN PUBLIC KEY-----\n"
                + "MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEAy9J2f0c5ULnpHQ/HE+Rj\n"
                + "WkLDcHDskEAbEuwyuxpEQAQUMsnsSCCNuW/K09gRpNbIGn3MgI3TKgHxLExGy7G3\n"
                + "ESMaT4adUzm0ebYegkBkUikIJEHuHKxVOFXQv26jOzXop4/ioB741zcKYZNdQfBa\n"
                + "ooFzHugXmjfqWxiZr4EhIIAaCEQ93Fcs8ZpFXdHlR6Wt0LOxU6uPnrHNcs2688st\n"
                + "GBT71H6rd5etBvq5llYCZT7UUORHwII/q7f+wDOzOLMEr5cAISS+aESGLevL2emY\n"
                + "nXB4b4L1EBxHa9oL420bdrmBGyxrMEOKtO4OCIAlQFgPRs5TpBjZsDUImJ2tqZuA\n"
                + "sQIDAQAB\n"
                + "-----END PUBLIC KEY-----";
        byte[] permData = EncryptorUtil.loadPermKey(publicKeyContent);
        publicKey = EncryptorUtil.loadX509EncodedPublicKey(permData, "RSA");
        String privateKeyContent = "-----BEGIN PRIVATE KEY-----\n"
                + "MIIEvQIBADANBgkqhkiG9w0BAQEFAASCBKcwggSjAgEAAoIBAQDL0nZ/RzlQuekd\n"
                + "D8cT5GNaQsNwcOyQQBsS7DK7GkRABBQyyexIII25b8rT2BGk1sgafcyAjdMqAfEs\n"
                + "TEbLsbcRIxpPhp1TObR5th6CQGRSKQgkQe4crFU4VdC/bqM7Neinj+KgHvjXNwph\n"
                + "k11B8FqigXMe6BeaN+pbGJmvgSEggBoIRD3cVyzxmkVd0eVHpa3Qs7FTq4+esc1y\n"
                + "zbrzyy0YFPvUfqt3l60G+rmWVgJlPtRQ5EfAgj+rt/7AM7M4swSvlwAhJL5oRIYt\n"
                + "68vZ6ZidcHhvgvUQHEdr2gvjbRt2uYEbLGswQ4q07g4IgCVAWA9GzlOkGNmwNQiY\n"
                + "na2pm4CxAgMBAAECggEAEHVSNDzgF/CrLjmT7btHeoZhmbbEo3FJvmFsR0d7s1+g\n"
                + "8ej0N27JguvQCQMtiY3+YoU9+jN5la7KdrVCEjire6rF+R35njrOo/VcyU/ByhCe\n"
                + "I69fNtmDmCT10j9w1tsnikBIIH3fwiEjqXVo1mY+K1kgnqJHJaDWP7zgzBc1QZZx\n"
                + "nYaBGwcrMZ42ltZ7BxPxpbTnbe84MNzXodaHLP+X7xiLIDDA7h2l9KMp36+R/bfU\n"
                + "M03NAroEGNceTz+fH7X4Iez0iEpWues7RkM9wK3el59qV6mGN8zUAPUu6mmr7y/3\n"
                + "FOOAW4ZC5WpFuf6+LLymini3lOKKugKuQM1pfM83MQKBgQDpYlF7/ge210ADFa58\n"
                + "Qzdi5vCWCo3wVTiyh+uFGVicSzaTsOFGhi7NjCd8tOoEkO8zOy5OYt/7DjVm5EZi\n"
                + "0JLaYo1zvP0jQ95jkHYRKC3xlcUZwJfy7fzJ+jnDYlFjAHdKaYXndQn/Uqpmi43t\n"
                + "S6krrYr5HXiJhlrKT85K0tlsHwKBgQDfksk4mmD2WunTWwyuNvvmNqbM+XWPzZVV\n"
                + "B/9hOFq4VmyFg/vEliWIGdPj7SfMbLNh2jWrKpjX7H71NHTXsf1Xx0bE1TaNlbHt\n"
                + "6TCmL+m9mOP4Xdkdi9Hn+crb+HgZjqT7cRcSMbafIu7xZFlYfSg/jbBjWXAmiMrx\n"
                + "rv59Pap5LwKBgQDh9YsnHYCiii0zz14seXe6jhYJbxaVxi0qzWY+a5fbWwbwX6T8\n"
                + "/xV5dWUV3KNm4Fx3oajnw9tP2yXhBMsRCRfl0N1bXXNJHYDHrSpi2iABcxxuHoX/\n"
                + "cmP5ugcLILnjvKPCrAA1ZJ/VUFgjCKLVSRf1bgTLxLjbjfWBQ1tcHmDbyQKBgEFP\n"
                + "txqi9pphGpeUrJKkG1g4NOgCI9a7ftlVOcRj2xSoopEqaj0Wg6ZLrTuTRyIPyyNV\n"
                + "xIHZMsc5HilxhoSQSWsAGutbQdGAnnbavUx/CLBLXqVqfQeFle9HaHx0DFmi8w1F\n"
                + "DzFQdoHsiZLY9sTD4yMVuCZ9tSZ8pZSOw2dAwXEfAoGAULam4rJRsbeiaYikxgFl\n"
                + "aDfktuDxrdur3SjL5jzCgntwHv2/sOPFcK5kZvpEBUNdNpVV+9WpbaWaXBs0id+1\n"
                + "D0u7pIWRJa5Px6SPrGzveIwjMIjEdoPfVp9+5JG1pvC+L55OInSE+wKUbvvbkHqI\n"
                + "7GN6fA0madpJ2CbM0Be4mjo=\n"
                + "-----END PRIVATE KEY-----";
        permData = EncryptorUtil.loadPermKey(privateKeyContent);
        privateKey = EncryptorUtil.loadPrivateKey(permData, "RSA");
        doTestJWT(publicKey, privateKey);

        // - (JDK17: Remove support for sect571k1 as it is no longer supported by Java-17 #1620)
        //k = EncryptorUtil.generateKeyPair("EC", 571);
        //3.1 ES256
        k = JwtUtil.buildSigningParsingKeyPair(Jwts.SIG.ES256);
        publicKey = k.getPublic();
        privateKey = k.getPrivate();
        doTestJWT(publicKey, privateKey);

        //3.2 ES384
        k = JwtUtil.buildSigningParsingKeyPair(Jwts.SIG.ES384);
        publicKey = k.getPublic();
        privateKey = k.getPrivate();
        doTestJWT(publicKey, privateKey);

        //3.3 ES512
        k = JwtUtil.buildSigningParsingKeyPair(Jwts.SIG.ES512);
        publicKey = k.getPublic();
        privateKey = k.getPrivate();
        doTestJWT(publicKey, privateKey);

        //4.1 RS256
        k = JwtUtil.buildSigningParsingKeyPair(Jwts.SIG.RS256);
        publicKey = k.getPublic();
        privateKey = k.getPrivate();
        doTestJWT(publicKey, privateKey);

        //4.2 RS384
        k = JwtUtil.buildSigningParsingKeyPair(Jwts.SIG.RS384);
        publicKey = k.getPublic();
        privateKey = k.getPrivate();
        doTestJWT(publicKey, privateKey);

        //4.3 RS512
        k = JwtUtil.buildSigningParsingKeyPair(Jwts.SIG.RS512);
        publicKey = k.getPublic();
        privateKey = k.getPrivate();
        doTestJWT(publicKey, privateKey);

        //5.1 PS256
        k = JwtUtil.buildSigningParsingKeyPair(Jwts.SIG.PS256);
        publicKey = k.getPublic();
        privateKey = k.getPrivate();
        doTestJWT(publicKey, privateKey);

        //5.2 PS384
        k = JwtUtil.buildSigningParsingKeyPair(Jwts.SIG.PS384);
        publicKey = k.getPublic();
        privateKey = k.getPrivate();
        doTestJWT(publicKey, privateKey);

        //5.3 PS512
        k = JwtUtil.buildSigningParsingKeyPair(Jwts.SIG.PS512);
        publicKey = k.getPublic();
        privateKey = k.getPrivate();
        doTestJWT(publicKey, privateKey);
    }

    private void doTestJWT(Key key, Key privateKey) {
        String id = "id1";
        String issuer = "issuer1";
        String groups = " group1 , group2 , ";
        String audience1 = "aaa";
        String audience2 = "bbb";
        Collection<String> audience = List.of(audience1, audience2);
        int ttlSeconds = 60;
        long tsStart = System.currentTimeMillis();
        //String token = JwtUtil.createJWT_091(algorithm, privateKey, id, issuer, groups, audience, ttlSeconds);
        String token = JwtUtil.createJWT(privateKey, ttlSeconds, id, issuer, groups, audience);
        System.out.println("token1=" + token);

        PublicKey publicKey;
        SecretKey secretKey;

        Claims c = JwtUtil.parseJWT(key, token).getPayload();
        assertEquals(id, c.getId());
        assertEquals(issuer, c.getIssuer());
        assertEquals(groups, c.getSubject());
        Set<String> jwtAudience = c.getAudience();
        assertTrue(jwtAudience.contains(audience1));
        assertTrue(jwtAudience.contains(audience2));
        assertEquals(jwtAudience.size(), 2);
        // test groups
        String[] groupA = FormatterUtil.parseCsv(c.getSubject());
        assertEquals(2, groupA.length);
        assertEquals("group1", groupA[0]);
        assertEquals("group2", groupA[1]);
        // text exp        
        Date exp = c.getExpiration();
        System.out.println("exp=" + exp);
        long ttl = exp.getTime() - tsStart;
        assertTrue(ttlSeconds * 1000 >= ttl, "ttlSeconds=" + ttlSeconds + " should be greater than ttl=" + ttl);

        // test no expire date
        int NO_EXPIRE = 0;
        //token = JwtUtil.createJWT_091(algorithm, privateKey, "Changski", issuer, "TenantUserGroup, TenantAdminGroup", audience, NO_EXPIRE);
        token = JwtUtil.createJWT(privateKey, NO_EXPIRE, "Changski", issuer, "TenantUserGroup, TenantAdminGroup", audience);
        System.out.println("token2=" + token);
        c = JwtUtil.parseJWT(key, token).getPayload();
        exp = c.getExpiration();
        System.out.println("exp2=" + exp);
        assertNull(exp);

        doPerformanceTest(key, privateKey, 1000);
    }

    private void doPerformanceTest(Key publicKey, Key privateKey, int max) {
        String id = "id1";
        String issuer = "issuer1";
        String groups = " group1 , group2 , ";
        String audience1 = "aaa";
        String audience2 = "bbb";
        Collection<String> audience = List.of(audience1, audience2);
        int ttlSeconds = 60;
        String token = null;
        long start = System.currentTimeMillis();
        for (int i = 0; i < max; i++) {
            //token = JwtUtil.createJWT_091(algorithm, privateKey, id, issuer, groups, audience, ttlSeconds);
            token = JwtUtil.createJWT(privateKey, ttlSeconds, id, issuer, groups, audience);
        }
        long end = System.currentTimeMillis();
        long cost = end - start;
        String res = " : createJWT." + max + "=" + cost + "ms\n";
        //System.out.println(algorithm + ": createJWT." + max + "=" + cost + "ms");

        Jws<Claims> jwt = null;
        start = System.currentTimeMillis();
        for (int i = 0; i < max; i++) {
            jwt = JwtUtil.parseJWT(publicKey, token);
            Claims c = jwt.getPayload();
        }
        end = System.currentTimeMillis();
        cost = end - start;

        String alg = jwt.getHeader().getAlgorithm();
        System.out.println(alg + res + alg + " : parseJWT." + max + "=" + cost + "ms");
    }

    @Test(expectedExceptions = ExpiredJwtException.class)
    public void testExpiredJwtException() {
        String id = "id1";
        String issuer = "issuer1";
        String groups = " group1 , group2 , ";
        String audience1 = "aaa";
        String audience2 = "bbb";
        Collection<String> audience = List.of(audience1, audience2);
        int ttlSeconds = 1;
        Key privateKey = Jwts.SIG.HS512.key().build();
        String token = JwtUtil.createJWT(privateKey, ttlSeconds, id, issuer, groups, audience);
        System.out.println("expiredtoken=" + token);
        try {
            TimeUnit.SECONDS.sleep(2);
        } catch (InterruptedException ex) {
        }
        Claims c = JwtUtil.parseJWT(privateKey, token).getPayload();
    }

    @Test(expectedExceptions = JwtException.class)
    public void testMalformedJwtException_wrongHeader() {
        Claims c = JwtUtil.parseJWT(key, INVALID_TOLEN_head).getPayload();
    }

    @Test(expectedExceptions = JwtException.class)
    public void testSignatureException_wrongKey() {
        //String newkey = JwtUtil.buildSigningKey(algorithm);
        Key privateKey = Jwts.SIG.HS512.key().build();
        Claims c = JwtUtil.parseJWT(privateKey, NON_EXPIRE_TOLEN).getPayload();
    }

    @Test(expectedExceptions = JwtException.class)
    public void testSignatureException_Mid() {
        Claims c = JwtUtil.parseJWT(key, INVALID_TOLEN_mid).getPayload();
    }

    @Test(expectedExceptions = JwtException.class)
    public void testSignatureException_End() {
        Claims c = JwtUtil.parseJWT(key, INVALID_TOLEN_tail).getPayload();
    }
}
