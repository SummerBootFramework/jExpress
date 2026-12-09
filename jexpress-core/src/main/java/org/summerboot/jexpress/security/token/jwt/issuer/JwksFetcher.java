package org.summerboot.jexpress.security.token.jwt.issuer;

import java.io.IOException;
import java.net.URI;

/**
 * Downloads a JWKS document.
 */
@FunctionalInterface
public interface JwksFetcher {
    String fetch(URI url) throws IOException;
}
