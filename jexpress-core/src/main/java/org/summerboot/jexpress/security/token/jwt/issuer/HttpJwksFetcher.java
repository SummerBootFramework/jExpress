package org.summerboot.jexpress.security.token.jwt.issuer;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * HTTPS only, no redirects, timeouts, and a response size limit.
 */
public class HttpJwksFetcher implements JwksFetcher {
    public static final int MAX_BYTES = 1024 * 1024;

    private final HttpClient client;
    private final Duration readTimeout;

    public HttpJwksFetcher(Duration connectTimeout, Duration readTimeout) {
        this.client = HttpClient.newBuilder().connectTimeout(connectTimeout).followRedirects(HttpClient.Redirect.NEVER).build();
        this.readTimeout = readTimeout;
    }

    @Override
    public String fetch(URI url) throws IOException {
        if (!"https".equalsIgnoreCase(url.getScheme())) {
            throw new IOException("JWKS url must be https: " + url);
        }
        try {
            HttpRequest request = HttpRequest.newBuilder(url).timeout(readTimeout).header("Accept", "application/json").GET().build();
            HttpResponse<InputStream> response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream in = response.body()) {
                if (response.statusCode() != 200) {
                    throw new IOException("JWKS endpoint returned HTTP " + response.statusCode() + ": " + url);
                }
                byte[] body = in.readNBytes(MAX_BYTES + 1);
                if (body.length > MAX_BYTES) {
                    throw new IOException("JWKS response is larger than " + MAX_BYTES + " bytes: " + url);
                }
                return new String(body, java.nio.charset.StandardCharsets.UTF_8);
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while fetching JWKS: " + url, ex);
        }
    }
}
