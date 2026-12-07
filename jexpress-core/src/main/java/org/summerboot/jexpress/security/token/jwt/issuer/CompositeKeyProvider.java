package org.summerboot.jexpress.security.token.jwt.issuer;

import java.security.PublicKey;
import java.util.List;

/**
 * Asks the providers in order, the first key found wins (e.g. static keys before JWKS).
 */
public class CompositeKeyProvider implements JwtKeyProvider {
    private final List<JwtKeyProvider> providers;

    public CompositeKeyProvider(List<JwtKeyProvider> providers) {
        this.providers = List.copyOf(providers);
    }

    @Override
    public PublicKey find(String kid) {
        for (JwtKeyProvider p : providers) {
            PublicKey key = p.find(kid);
            if (key != null) {
                return key;
            }
        }
        return null;
    }
}
