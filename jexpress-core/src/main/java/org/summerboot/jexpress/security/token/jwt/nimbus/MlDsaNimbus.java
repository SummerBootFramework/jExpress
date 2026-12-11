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

package org.summerboot.jexpress.security.token.jwt.nimbus;

import com.nimbusds.jose.CriticalHeaderParamsAware;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.JWSSigner;
import com.nimbusds.jose.JWSVerifier;
import com.nimbusds.jose.crypto.impl.CriticalHeaderParamsDeferral;
import com.nimbusds.jose.jca.JCAContext;
import com.nimbusds.jose.util.Base64URL;
import org.summerboot.jexpress.security.token.jwt.jjwt.MlDsaJwsAlgorithm;

import java.security.PrivateKey;
import java.security.PublicKey;
import java.util.Set;

/**
 * ML-DSA (FIPS 204, post-quantum) JWS signer and verifier for Nimbus, which has no built-in support.
 * JOSE ids: ML-DSA-44, ML-DSA-65, ML-DSA-87. The signature is made by the JDK (24+) or BouncyCastle, see {@link MlDsaJwsAlgorithm}.
 *
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
final class MlDsaNimbus {

    private static final Set<JWSAlgorithm> ALGORITHMS = Set.of(new JWSAlgorithm("ML-DSA-44"), new JWSAlgorithm("ML-DSA-65"), new JWSAlgorithm("ML-DSA-87"));

    private MlDsaNimbus() {
    }

    static boolean isMlDsaAlgorithm(JWSAlgorithm alg) {
        return ALGORITHMS.contains(alg);
    }

    private static MlDsaJwsAlgorithm algorithm(JWSHeader header) throws JOSEException {
        MlDsaJwsAlgorithm alg = MlDsaJwsAlgorithm.forId(header.getAlgorithm().getName());
        if (alg == null) {
            throw new JOSEException("Unsupported ML-DSA algorithm: " + header.getAlgorithm());
        }
        return alg;
    }

    static final class Signer implements JWSSigner {
        private final PrivateKey key;
        private final JCAContext context = new JCAContext();

        Signer(PrivateKey key) {
            this.key = key;
        }

        @Override
        public Set<JWSAlgorithm> supportedJWSAlgorithms() {
            return ALGORITHMS;
        }

        @Override
        public JCAContext getJCAContext() {
            return context;
        }

        @Override
        public Base64URL sign(JWSHeader header, byte[] signingInput) throws JOSEException {
            MlDsaJwsAlgorithm alg = algorithm(header);
            if (alg != MlDsaJwsAlgorithm.forKey(key)) { // the header alg must be the parameter set of the key
                throw new JOSEException("Key is not an " + alg.getId() + " key");
            }
            try {
                return Base64URL.encode(alg.sign(key, signingInput));
            } catch (SecurityException ex) {
                throw new JOSEException(ex.getMessage(), ex);
            }
        }
    }

    static final class Verifier implements JWSVerifier, CriticalHeaderParamsAware {
        private final PublicKey key;
        private final JCAContext context = new JCAContext();
        private final CriticalHeaderParamsDeferral critPolicy = new CriticalHeaderParamsDeferral();

        Verifier(PublicKey key) {
            this.key = key;
        }

        @Override
        public Set<JWSAlgorithm> supportedJWSAlgorithms() {
            return ALGORITHMS;
        }

        @Override
        public JCAContext getJCAContext() {
            return context;
        }

        @Override
        public Set<String> getProcessedCriticalHeaderParams() {
            return critPolicy.getProcessedCriticalHeaderParams();
        }

        @Override
        public Set<String> getDeferredCriticalHeaderParams() {
            return critPolicy.getDeferredCriticalHeaderParams();
        }

        @Override
        public boolean verify(JWSHeader header, byte[] signingInput, Base64URL signature) throws JOSEException {
            if (!critPolicy.headerPasses(header)) { // RFC 7515 4.1.11: a token with a critical extension this verifier does not understand must be rejected
                return false;
            }
            try {
                return algorithm(header).verify(key, signingInput, signature.decode());
            } catch (SecurityException ex) {
                throw new JOSEException(ex.getMessage(), ex);
            }
        }
    }
}
