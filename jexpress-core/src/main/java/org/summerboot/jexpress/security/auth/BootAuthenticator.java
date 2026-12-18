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
package org.summerboot.jexpress.security.auth;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import io.netty.handler.codec.http.HttpHeaderNames;
import io.netty.handler.codec.http.HttpHeaders;
import io.netty.handler.codec.http.HttpResponseStatus;
import org.apache.commons.lang3.StringUtils;
import org.summerboot.jexpress.api.auth.Authenticator;
import org.summerboot.jexpress.api.auth.Caller;
import org.summerboot.jexpress.api.auth.User;
import org.summerboot.jexpress.api.cache.AuthTokenCache;
import org.summerboot.jexpress.api.common.BootErrorCode;
import org.summerboot.jexpress.api.common.BootPoi;
import org.summerboot.jexpress.api.common.Err;
import org.summerboot.jexpress.api.common.RequestProcessor;
import org.summerboot.jexpress.api.common.SessionContext;
import org.summerboot.jexpress.boot.BootConstants;
import org.summerboot.jexpress.boot.lifecycle.auth.AuthenticatorListener;
import org.summerboot.jexpress.infra.netty.util.NioHttpUtil;
import org.summerboot.jexpress.security.SecurityUtil;
import org.summerboot.jexpress.security.auth.config.AuthConfig;
import org.summerboot.jexpress.security.token.jwt.JwtAgent;
import org.summerboot.jexpress.security.token.jwt.JwtAuthException;
import org.summerboot.jexpress.security.token.jwt.JwtClaims;
import org.summerboot.jexpress.security.token.jwt.JwtClaimsBuilder;
import org.summerboot.jexpress.security.token.jwt.JwtExpiredException;
import org.summerboot.jexpress.security.token.jwt.JwtHeader;
import org.summerboot.jexpress.security.token.jwt.issuer.JwtIssuerConfig;
import org.summerboot.jexpress.security.token.jwt.issuer.MultiIssuerJwtAgent;
import org.summerboot.jexpress.util.format.FormatterUtil;

import javax.naming.NamingException;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
@Singleton
public abstract class BootAuthenticator implements Authenticator {

    @Inject(optional = true)
    protected AuthenticatorListener authenticatorListener;

    @Inject
    protected AuthTokenCache authTokenCache;

    /**
     * @param username
     * @param pwd
     * @param validForMinutes
     * @param context
     * @return
     * @throws NamingException
     */
    @Override
    public String signJWT(String username, String pwd, Object metaData, int validForMinutes, final SessionContext context) throws NamingException {
        //1. protect request body from being logged
        //ioc.logRequestBody(true);@Deprecated use @Log(requestBody = false, responseHeader = false) at @Controller method level

        // REF283-V5-03: too many failed logins of this user name or address: answered with 429 without asking the directory
        // REF283-V6-01: begin() reserves the attempt, so a burst of parallel guesses cannot get more than the limit through before the first failure is counted
        final LoginThrottle throttle = loginThrottle();
        final String address = callerAddress(context);
        final long waitMs = throttle == null ? 0 : throttle.begin(username, address);
        if (waitMs > 0) {
            long retryAfterSeconds = (waitMs + 999) / 1000;
            Err err = new Err(BootErrorCode.NIO_TOO_MANY_REQUESTS, null, "Too many login attempts, try again later", null, "login throttled for " + retryAfterSeconds + " seconds, address=" + SecurityUtil.sanitizeCRLF(address));
            context.error(err).status(HttpResponseStatus.TOO_MANY_REQUESTS).responseHeader(HttpHeaderNames.RETRY_AFTER.toString(), retryAfterSeconds);
            return null;
        }

        //2. signJWT caller against LDAP or DB
        final long start = System.nanoTime();
        Caller caller;
        boolean ended = false;
        try {
            context.poi(BootPoi.LDAP_BEGIN);
            caller = authenticate(username, pwd, metaData, authenticatorListener, context);
            context.poi(BootPoi.LDAP_END);
            if (throttle != null) {
                if (caller == null) {
                    throttle.failure(username, address); // REF283-V5-03: a wrong password and an unknown user name
                } else {
                    throttle.success(username, address);
                }
            }
            ended = true;
        } finally {
            if (!ended && throttle != null) {
                throttle.release(username, address); // REF283-V6-01: a directory that is down throws: not a failed login, but the reservation is given back
            }
        }
        if (caller == null) {
            padFailedLogin(start);
        }
        context.caller(caller);
        return signJWT(caller, validForMinutes, context);
    }

    /**
     * REF283-V5-03: the counters of the failed logins, in the memory of this node. Override it to share them between the nodes of a cluster, null = no throttling
     */
    protected LoginThrottle loginThrottle() {
        return AuthConfig.cfg.getLoginThrottle();
    }

    /**
     * REF283-V5-03: the address of the TCP peer, without the port.
     * REF283-V6-02: for IPv6 it is the /64 prefix ({@code 2001:db8:1:2::/64}): a client has the whole /64, and an attacker who takes a new source address of it for every guess would get a new counter every time
     */
    protected static String callerAddress(SessionContext context) {
        SocketAddress remote = context == null ? null : context.remoteIP();
        if (remote instanceof InetSocketAddress inet) {
            InetAddress ip = inet.getAddress();
            if (ip == null) {
                return inet.getHostString();
            }
            if (ip instanceof Inet6Address) {
                byte[] b = ip.getAddress();
                return String.format("%x:%x:%x:%x::/64", (b[0] & 0xff) << 8 | b[1] & 0xff, (b[2] & 0xff) << 8 | b[3] & 0xff, (b[4] & 0xff) << 8 | b[5] & 0xff, (b[6] & 0xff) << 8 | b[7] & 0xff);
            }
            return ip.getHostAddress();
        }
        return remote == null ? "unknown" : remote.toString();
    }

    /**
     * REF283-V5-03: a failed login is answered after at least login.failure.minDuration.milliseconds, whatever the reason: the directory answers an unknown user name faster than a wrong password
     */
    protected void padFailedLogin(long startNanoTime) {
        long minMs = AuthConfig.cfg.getLoginFailureMinDurationMs();
        if (minMs <= 0) {
            return;
        }
        long remainingMs = minMs - TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanoTime);
        if (remainingMs > 0) {
            try {
                TimeUnit.MILLISECONDS.sleep(remainingMs);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        }
    }

    @Override
    public String signJWT(Caller caller, int validForMinutes, final SessionContext context) {
        if (caller == null) {
            context.error(Err.UNAUTHORIZED_401).status(HttpResponseStatus.UNAUTHORIZED);
            return null;
        }

        //3. format JWT and set token TTL from caller
        JwtClaimsBuilder builder = toJwt(caller, context.txId()); // REF283-9

        //5. create JWT
        // override caller TTL if validForMinutes is greater than 0
        Duration tokenTTL = Duration.ofMinutes(validForMinutes);
        String token = AuthConfig.cfg.getJwtAgent().sign(builder, tokenTTL); // REF283-9
        if (authenticatorListener != null) {
            authenticatorListener.onLoginSuccess(caller.getUid(), token);
        }
        return token;
    }

    /**
     * @param username
     * @param password
     * @param metaData
     * @param listener
     * @param context
     * @return
     * @throws NamingException
     */
    abstract protected Caller authenticate(String username, String password, Object metaData, AuthenticatorListener listener, final SessionContext context) throws NamingException;

    /**
     * REF283-9: Convert Caller to auth token, override this method to implement
     * customized token format
     *
     * @param caller
     * @param txId
     * @return formatted auth token builder
     */
    @Override
    public JwtClaimsBuilder toJwt(Caller caller, String txId) {
        String jti = caller.getTenantId() + "-" + caller.getId() + "@" + txId; // tenantId-userId@txId
        String issuer = AuthConfig.cfg.getJwtIssuer();
        String userName = caller.getUid();
        Set<String> groups = caller.getGroups();
       /*String groupsCsv = groups == null || groups.size() < 1
               ? null
               : groups.stream().collect(Collectors.joining(","));
       String audience = groupsCsv;*/

        JwtClaimsBuilder builder = new JwtClaimsBuilder(); // REF283-9
        builder.id(jti)
                .issuer(issuer)
                .subject(userName);
        Set<String> audience = AuthConfig.cfg.getJwtSignAudience(); // REF283-18.6, REF284-1: every recipient of jwt.sign.audience, not jwt.self.parse.audience (that one is for the tokens received)
        builder.audience(audience); // ignored if empty
       /*if (AuthConfig.cfg.isJwtCopyAudToGroupsClaim()) { // REF283-14
           builder.audience(groups); // REF283-9
       }*/
        if (groups != null && !groups.isEmpty()) {
            builder.claim(AuthConfig.cfg.getJwtGroupsClaim(), new ArrayList<>(groups)); // REF283-14
        }
//        if (caller.getId() != null) {
//            builder.claim(KEY_CALLERID, caller.getId());
//        }
//        if (caller.getTenantId() != null) {
//            builder.claim(KEY_TENANTID, caller.getTenantId());
//        }
        if (StringUtils.isNotBlank(caller.getTenantName())) {
            builder.claim(KEY_TENANTNAME, caller.getTenantName());
        }
        Set<Map.Entry<String, Object>> callerCustomizedFields = caller.customizedFields();
        if (callerCustomizedFields != null) {
            for (Map.Entry<String, Object> entry : callerCustomizedFields) {
                if (StringUtils.isBlank(entry.getKey()) || entry.getValue() == null) {
                    continue;
                }
                builder.claim(entry.getKey(), entry.getValue());
            }
        }
        Long tokenTtlSec = caller.getTokenTtlSec();
        if (tokenTtlSec != null) {
            Duration tokenTTL = Duration.ofSeconds(tokenTtlSec);
            builder.expireAfter(tokenTTL); // REF283-9
        }
        return builder;
    }

    public static JwtClaims parseJWT(String jwt) {
        return AuthConfig.cfg.getJwtAgent().parse(jwt); // REF283-9
    }

    //    private static final String KEY_CALLERID = "callerId";
//    private static final String KEY_TENANTID = "tenantId";
    private static final String KEY_TENANTNAME = "tenantName";

    /**
     * REF283-9: Convert Caller back from auth token, override this method to implement
     * customized token format
     *
     * @param claims
     * @return Caller
     */
    public static Caller fromJwt(JwtClaims claims) {
        JwtAgent agent = AuthConfig.cfg.getJwtAgent();
        JwtIssuerConfig channel = agent instanceof MultiIssuerJwtAgent m ? m.channelConfig(claims.getIssuer()) : null; // REF283-14
        return fromJwt(claims, AuthConfig.cfg.getJwtIssuer(), channel);
    }

    /**
     * REF283-14: a token of another issuer without channel settings gets no group
     */
    public static Caller fromJwt(JwtClaims claims, String selfIssuer) {
        return fromJwt(claims, selfIssuer, null);
    }

    /**
     * @return true if the token has no iss or the iss is this service's jwt.issuer, false for a token of another issuer (channel)
     */
    public static boolean isOwnToken(JwtClaims claims, String selfIssuer) {
        String iss = claims.getIssuer();
        return StringUtils.isBlank(iss) || iss.equals(selfIssuer);
    }

    /**
     * The key of a token in the logout blacklist, used by both verifyToken and logoutToken: iss|jti for every token, so that equal jti of different issuers
     * do not collide. A token without jti uses a hash of the token, so that tokens without jti do not share one key.
     * Note: blacklist entries created before this format (plain jti) no longer match.
     */
    public static String blacklistKey(JwtClaims claims, String token) {
        String id = claims.getId();
        if (StringUtils.isBlank(id)) {
            id = "sha256:" + HexFormat.of().formatHex(sha256(token));
        }
        String iss = claims.getIssuer();
        return (iss == null ? "" : iss) + "|" + id;
    }

    private static byte[] sha256(String token) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(String.valueOf(token).getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    /**
     * Only the jti of a token of this service is parsed into tenantId and userId, the jti of another issuer is not trusted: tenantId and userId stay 0.
     */
    public static Caller fromJwt(JwtClaims claims, String selfIssuer, JwtIssuerConfig channel) {
        //String issuer = claims.getIssuer();
        String userName = claims.getSubject();
        Set<String> audience = claims.getAudience();
//        Long userId = claims.get(KEY_CALLERID, Long.class);
//        Long tenantId = claims.get(KEY_TENANTID, Long.class);
        String jti = claims.getId(); // tenantId-userId@txId
        Long tenantId = 0L, userId = 0L;
        boolean own = isOwnToken(claims, selfIssuer);
        // parse jti into tenantId and userId
        try {
            String[] arr0 = own ? FormatterUtil.parseDsv(jti, "-") : null;
            if (arr0 != null && arr0.length > 1) {
                tenantId = Long.parseLong(arr0[0]);
                String[] arr1 = FormatterUtil.parseDsv(arr0[1], "@");
                userId = Long.parseLong(arr1[0]);
            }
        } catch (Exception ex) {
            //ignore
        }
        String tenantName = claims.get(KEY_TENANTNAME, String.class);

        User caller = new User(jti, tenantId, tenantName, userId, userName);
        caller.setUsersRoleMappingEnabled(own); // REF283-16.1
        // REF283-V5-02: an own token keeps the tenantId and userId of its jti and has no issuer. The jti of another issuer is not parsed
        // (its tenantId and userId are 0), so that caller is identified by issuer + uid (sub)
        if (!own) {
            caller.setIssuer(claims.getIssuer());
        }

        // REF283-14: groups come from the groups claim, never from aud of another issuer
        String groupsClaim = own ? AuthConfig.cfg.getJwtGroupsClaim() : channel == null ? null : channel.groupsClaim();
        if (own) {
            claims.getStringSet(groupsClaim).forEach(caller::addGroup);
        } else if (channel != null) {
            channel.resolveGroups(claims).forEach(caller::addGroup);
        }
        // REF283-14: jwt.self.parse.copyAudToGroupsClaim (AuthConfig) is read-only: tokens issued before REF283-14 have the groups only in aud, toJwt never writes aud
        if (own && AuthConfig.cfg.isJwtCopyAudToGroupsClaim()) {
            for (String group : audience) {
                caller.addGroup(group);
                if (BootConstants.CFG_JWT_AUD_AS_CSV && audience.size() == 1) {
                    String[] arr = FormatterUtil.parseCsv(group);
                    if (arr != null) {
                        for (String g : arr) {
                            if (StringUtils.isNotBlank(g)) {
                                caller.addGroup(g);
                            }
                        }
                    }
                }
            }
        }

        Set<String> keys = claims.keySet();
        if (keys != null) {
            for (String key : keys) {
                Object v = claims.get(key);
                caller.setCustomizedField(key, v);
            }
        }
        caller.removeCustomizedField(JwtClaims.AUDIENCE); // REF283-9
        if (groupsClaim != null) {
            caller.removeCustomizedField(groupsClaim); // REF283-14: already converted to groups, do not re-issue the raw claim
        }
        caller.removeCustomizedField(JwtClaims.EXPIRATION); // REF283-9
        caller.removeCustomizedField(JwtClaims.ID); // REF283-9
        caller.removeCustomizedField(JwtClaims.ISSUED_AT); // REF283-9
        caller.removeCustomizedField(JwtClaims.ISSUER); // REF283-9
        caller.removeCustomizedField(JwtClaims.NOT_BEFORE); // REF283-9
        caller.removeCustomizedField(JwtClaims.SUBJECT); // REF283-9
//        caller.removeCustomizedField(KEY_CALLERID);
//        caller.removeCustomizedField(KEY_TENANTID);

        return caller;
    }

    /**
     * Retrieve token based on RFC 6750 - The OAuth 2.0 Authorization Framework
     * override this method to get customized token
     *
     * @param httpRequestHeaders
     * @return
     */
    public static String getBearerToken(HttpHeaders httpRequestHeaders) {
        if (httpRequestHeaders == null) {
            return null; // REF282-1
        }
        String authHeaderValue = httpRequestHeaders.get(HttpHeaderNames.AUTHORIZATION);
        return getBearerToken(authHeaderValue);
    }

    public static boolean hasBearerToken(HttpHeaders httpRequestHeaders) {
        return StringUtils.isNotBlank(getBearerToken(httpRequestHeaders));
    }

    /**
     * Retrieve token based on RFC 6750 - The OAuth 2.0 Authorization Framework
     * override this method to get customized token
     *
     * @param authHeaderValue "Bearer jwt"
     * @return
     */
    public static String getBearerToken(String authHeaderValue) {
        // return authHeaderValue.substring(BearerAuthCredential.BEARER_TYPE.length()).trim();
        if (StringUtils.isBlank(authHeaderValue) || !authHeaderValue.startsWith(NioHttpUtil.HTTP_HEADER_AUTH_TYPE + " ")) {
            return null;
        }
        String[] a = authHeaderValue.split(" ");
        if (a.length < 2) {
            return null;
        }
        authHeaderValue = a[1];
        if (StringUtils.isBlank(authHeaderValue)) {
            return null;
        }
        return authHeaderValue;
    }

    /**
     * @param httpRequestHeaders
     * @param cache
     * @param errorCode
     * @param context
     * @return
     */
    @Override
    public Caller verifyToken(HttpHeaders httpRequestHeaders, AuthTokenCache cache, Integer errorCode, SessionContext context) {
        String authToken = getBearerToken(httpRequestHeaders);
        return verifyToken(authToken, cache, errorCode, context);
    }

    protected String getJwtFilterKey() {
        return AuthConfig.cfg.getJwtFilterKey();
    }

    protected Set<String> getJwtFilterWhitelist() {
        return AuthConfig.cfg.getJwtFilterWhitelist();
    }

    protected Set<String> getJwtFilterBlacklist() {
        return AuthConfig.cfg.getJwtFilterBlacklist();
    }

    /**
     * REF284-2: a jwt.all.parse.filter.by that starts with this prefix selects a parameter of the JOSE header (header.kid, header.typ, header.alg),
     * any other value is a claim. The prefix is explicit, so a claim with the name of a header parameter (typ is a claim of Keycloak tokens) is never taken for the header
     */
    public static final String JWT_FILTER_HEADER_PREFIX = "header.";

    /**
     * REF284-2: applies jwt.all.parse.filter.by with the whitelist and the blacklist to the claim, or to the header parameter, of a token. A token without it is filtered as the text null.
     * REF284-3: a list (the groups, the aud) is filtered value by value, whatever the order: the whitelist needs one whitelisted value, the blacklist blocks the token when one value is blacklisted
     *
     * @param claims the claims of a token that the JwtAgent has accepted
     * @param token  the same token, the header is only read when the filter is a header parameter
     * @return null if there is no filter or the token passes it, otherwise why it is blocked
     * @throws JwtAuthException if the header has to be read and is malformed (a duplicate parameter name is malformed)
     */
    protected String filterJwt(JwtClaims claims, String token) {
        final String key = getJwtFilterKey();
        if (key == null) {
            return null;
        }
        Object target = key.startsWith(JWT_FILTER_HEADER_PREFIX)
                ? JwtHeader.parse(token).get(key.substring(JWT_FILTER_HEADER_PREFIX.length()))
                : claims.get(key);
        return SecurityUtil.whitelistbalcklistilter("JWT." + key, filterValues(target), getJwtFilterWhitelist(), getJwtFilterBlacklist());
    }

    /**
     * REF284-3: the values that the filter checks: the elements of a list one by one (the order does not matter), any other attribute as its text, an attribute that a token does not have as the text null
     */
    private static List<String> filterValues(Object attribute) {
        if (attribute instanceof Collection<?> list) {
            List<String> values = new ArrayList<>(list.size());
            for (Object value : list) {
                values.add(String.valueOf(value));
            }
            return values; // an empty list is filtered as the text null by SecurityUtil
        }
        return List.of(String.valueOf(attribute));
    }

    /**
     * @param authToken
     * @param cache
     * @param errorCode
     * @param context
     * @return
     */
    @Override
    public Caller verifyToken(String authToken, AuthTokenCache cache, Integer errorCode, SessionContext context) {
        errorCode = errorCode == null ? overrideVerifyTokenErrorCode() : errorCode;
        Caller caller = null;
        if (authToken == null) {
            Err e = new Err(errorCode != null ? errorCode : BootErrorCode.AUTH_REQUIRE_TOKEN, null, "AuthToken is required", null);
            context.error(e).status(HttpResponseStatus.UNAUTHORIZED);
        } else {
            try {
                JwtClaims claims = parseJWT(authToken); // REF283-9
                String jti = blacklistKey(claims, authToken); // iss|jti
                context.callerId(jti);
                if (cache == null) {
                    cache = authTokenCache;
                }
                if (cache != null && cache.isBlacklist(jti)) {// because jti is used as blacklist key in logoutToken
                    Err e = new Err(errorCode != null ? errorCode : BootErrorCode.AUTH_EXPIRED_TOKEN, null, "AuthToken has been logout", null, "AuthToken has been logout: " + JwtAuthException.safe(jti)); // REF283-15
                    context.error(e).status(HttpResponseStatus.UNAUTHORIZED);
                } else {
                    String error = filterJwt(claims, authToken); // REF284-2
                    if (error == null) {
                        caller = fromJwt(claims);
                    } else {
                        Err err = new Err(BootErrorCode.AUTH_FORBIDDEN_JWT, null, "Blocked JWT", null, "Blocked JWT: " + error);
                        context.error(err).status(HttpResponseStatus.FORBIDDEN);
                    }
                }
            } catch (JwtExpiredException ex) { // REF283-9
                Err e = new Err(errorCode != null ? errorCode : BootErrorCode.AUTH_EXPIRED_TOKEN, null, "Expired AuthToken", null, "Expired AuthToken: " + ex);
                context.error(e).status(HttpResponseStatus.UNAUTHORIZED);
            } catch (JwtAuthException ex) { // REF283-9
                Err e = new Err(errorCode != null ? errorCode : BootErrorCode.AUTH_INVALID_TOKEN, null, "Invalid AuthToken", null, "Invalid AuthToken: " + ex);
                context.error(e).status(HttpResponseStatus.UNAUTHORIZED);
            }
        }
        context.caller(caller);
        return caller;
    }

    @Override
    public boolean customizedAuthorizationCheck(RequestProcessor processor, HttpHeaders httpRequestHeaders, String httpRequestPath, SessionContext context) throws Exception {
        return true;
    }

    protected Integer overrideVerifyTokenErrorCode() {
        return null;
    }

    /**
     * @param httpRequestHeaders
     * @param cache
     * @param context
     */
    @Override
    public void logoutToken(HttpHeaders httpRequestHeaders, AuthTokenCache cache, SessionContext context) {
        String authToken = getBearerToken(httpRequestHeaders);
        logoutToken(authToken, cache, context);
    }

    /**
     * @param authToken
     * @param cache
     * @param context
     */
    @Override
    public void logoutToken(String authToken, AuthTokenCache cache, SessionContext context) {
        try {
            JwtClaims claims = parseJWT(authToken); // REF283-9
            String jti = blacklistKey(claims, authToken); // iss|jti
            String uid = claims.getSubject();
            Date exp = claims.getExpiration();
            // REF283-9: a token without exp never expires, keep it blacklisted for 10 years
            long expireInMilliseconds = exp != null ? exp.getTime() - System.currentTimeMillis() : TimeUnit.DAYS.toMillis(3650); // REF283-9
            if (cache == null) {
                cache = authTokenCache;
            }
            if (cache != null) {
                cache.blacklist(jti, authToken, expireInMilliseconds);
            }
            if (authenticatorListener != null) {
                authenticatorListener.onLogout(claims, authToken, expireInMilliseconds);
            }
        } catch (JwtExpiredException ex) { // REF283-9
            //ignore
        } catch (JwtAuthException ex) { // REF283-9
            context.status(HttpResponseStatus.FORBIDDEN);
            return;
        }
        context.status(HttpResponseStatus.NO_CONTENT);
    }

    public static final String ERROR = "Bearer Authorization Failed: ";

    @Override
    public String oneTimeTokenAuthenticate(String wsURI, String jwt, SessionContext context) {
        //Claims claims = BootAuthenticator.parseJWT(jwt);
        //Caller caller = BootAuthenticator.fromJwt(claims);
        Caller caller = context.caller();
        if (caller == null) {
            caller = verifyToken(jwt, authTokenCache, null, context);
        }
        if (caller == null) {
            context.error(Err.UNAUTHORIZED_401).status(HttpResponseStatus.UNAUTHORIZED);
            return null;
        }

        if (StringUtils.isBlank(wsURI)) { // REF283-18.7
            context.status(HttpResponseStatus.BAD_REQUEST).error(new Err(BootErrorCode.BAD_REQUEST_DATA, null, "wsURI is required", null));
            return null;
        }
        String errorMsg = oneTimeTokenAuthorize(wsURI, caller, context);
        if (errorMsg != null) {
            context.status(HttpResponseStatus.FORBIDDEN)
                    .error(new Err(BootErrorCode.AUTH_NO_PERMISSION, null, errorMsg, null));
            return null; // REF283-16.5
        }
        String ott = SecurityUtil.generateOneTimeToken();
        authTokenCache.oneTimeTokenPut(ottCacheKey(wsURI, ott), caller, Duration.ofSeconds(AuthConfig.cfg.getOttTtlSeconds()).toMillis());
        return ott;
    }

    /**
     * REF283-18.7: the one-time token is bound to the wsURI it was authorized for, so it cannot be redeemed at another WebSocket endpoint.
     * The wsURI is hashed to keep the key unambiguous, a trailing / is ignored.
     */
    protected static String ottCacheKey(String wsURI, String oneTimeToken) {
        String uri = wsURI == null ? "" : wsURI.trim();
        while (uri.endsWith("/")) {
            uri = uri.substring(0, uri.length() - 1);
        }
        return HexFormat.of().formatHex(sha256(uri)) + ":" + oneTimeToken;
    }

    /**
     * Authorize caller
     *
     * @param wsURI
     * @param caller
     * @param context
     * @return null if caller is authorized, otherwise error message
     */
    protected String oneTimeTokenAuthorize(String wsURI, Caller caller, SessionContext context) {
        return null;
    }

    @Override
    public Caller oneTimeTokenVerifyAndDestroy(String wsURI, String oneTimeToken) {
        return authTokenCache.oneTimeTokenVerifyAndDestroy(ottCacheKey(wsURI, oneTimeToken)); // REF283-18.7
    }

}
