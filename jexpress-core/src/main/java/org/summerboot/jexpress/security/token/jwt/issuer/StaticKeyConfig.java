package org.summerboot.jexpress.security.token.jwt.issuer;

import java.io.File;

/**
 * @param kid  nullable, computed from the public key (RFC 7638 thumbprint) if not specified
 * @param file a "-----BEGIN PUBLIC KEY-----" PEM or an X.509 certificate (PEM or DER)
 */
public record StaticKeyConfig(String kid, File file) {
}
