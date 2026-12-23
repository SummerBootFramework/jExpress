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
package org.summerboot.jexpress.util.net;

import com.google.common.net.InetAddresses;

import java.net.InetAddress;

/**
 * REF284-R3Minor4: an IP address ({@code 10.0.0.5}, {@code 2001:db8::1}, {@code [::1]}, {@code fe80::1%eth0}) or a network in the CIDR notation ({@code 10.0.0.0/8}, {@code 2001:db8::/32}), an entry of a caller
 * address filter (see {@link CallerAddressRules}). It is compared with the bytes of the address of the caller, so an IPv6 address matches whatever way it is written: the JDK writes the address of a caller in
 * its full form ({@code 2001:db8:0:0:0:0:0:1}), an entry {@code 2001:db8::1} was never equal to it. The scope of a link local address ({@code %eth0}) is not a part of it, and an IPv4 address that a dual-stack
 * socket gives as an IPv4-mapped IPv6 address ({@code ::ffff:10.0.0.5}) is the IPv4 address ({@code ::ffff:10.0.0.0/104} is {@code 10.0.0.0/8}). Nothing is looked up in the DNS: a text that is not an address
 * literal is not an address.
 */
public final class IpRange {

    private final byte[] network;
    private final int prefixLength;
    private final String entry;

    private IpRange(byte[] network, int prefixLength, String entry) {
        this.network = network;
        this.prefixLength = prefixLength;
        this.entry = entry;
    }

    /**
     * @param entry an entry of a filter
     * @return the address or the network of the entry, null when the entry is not one (a host name, a regex)
     * @throws IllegalArgumentException the entry is an address with a prefix length that is not a number, or is too long for the address
     */
    public static IpRange parse(String entry) {
        if (entry == null) {
            return null;
        }
        String text = entry.trim();
        int slash = text.indexOf('/');
        String address = literalText(slash < 0 ? text : text.substring(0, slash));
        if (address == null) {
            return null;
        }
        byte[] bytes = InetAddresses.forString(address).getAddress(); // an IPv4-mapped IPv6 address is given as its IPv4 address
        int bits = bytes.length * 8;
        int prefixLength = bits;
        if (slash >= 0) {
            String prefix = text.substring(slash + 1).trim();
            try {
                prefixLength = Integer.parseInt(prefix);
            } catch (NumberFormatException ex) {
                throw new IllegalArgumentException("Invalid network \"" + entry + "\": the prefix length \"" + prefix + "\" is not a number");
            }
            if (bytes.length == 4 && address.indexOf(':') >= 0) { // ::ffff:10.0.0.0/104: the prefix length counts the 96 bits of ::ffff:
                if (prefixLength < 96 || prefixLength > 128) {
                    throw new IllegalArgumentException("Invalid network \"" + entry + "\": the prefix length of an IPv4-mapped IPv6 address is 96 to 128");
                }
                prefixLength -= 96;
            } else if (prefixLength < 0 || prefixLength > bits) {
                throw new IllegalArgumentException("Invalid network \"" + entry + "\": the prefix length of an IPv" + (bits == 32 ? 4 : 6) + " address is 0 to " + bits);
            }
        }
        return new IpRange(bytes, prefixLength, entry);
    }

    /**
     * @return the address of an IP literal ({@code [::1]} and {@code fe80::1%eth0} too), null when the text is not one
     */
    public static InetAddress parseLiteral(String text) {
        String address = literalText(text);
        return address == null ? null : InetAddresses.forString(address);
    }

    private static String literalText(String text) {
        if (text == null) {
            return null;
        }
        String address = text.trim();
        if (address.length() > 2 && address.charAt(0) == '[' && address.charAt(address.length() - 1) == ']') {
            address = address.substring(1, address.length() - 1);
        }
        int scope = address.indexOf('%');
        if (scope >= 0) {
            address = address.substring(0, scope);
        }
        return InetAddresses.isInetAddress(address) ? address : null;
    }

    /**
     * @return true when it is one address (an IPv4 address, or a network of 32 bits; an IPv6 address, or a network of 128 bits)
     */
    public boolean isSingleAddress() {
        return prefixLength == network.length * 8;
    }

    /**
     * @return the bytes of the address, or of the network
     */
    byte[] bytes() {
        return network.clone();
    }

    /**
     * @return the bytes that an address is compared with: an IPv4-mapped IPv6 address is its IPv4 address
     */
    static byte[] key(InetAddress address) {
        return unmapped(address.getAddress());
    }

    /**
     * @return true when the address is in this network (or is this address)
     */
    public boolean contains(InetAddress address) {
        return address != null && contains(key(address));
    }

    /**
     * @param bytes the bytes of an address (see {@link #key})
     */
    boolean contains(byte[] bytes) {
        if (bytes.length != network.length) {
            return false; // an IPv4 address is not in an IPv6 network, and the other way around
        }
        int full = prefixLength / 8;
        for (int i = 0; i < full; i++) {
            if (bytes[i] != network[i]) {
                return false;
            }
        }
        int rest = prefixLength % 8;
        if (rest == 0) {
            return true;
        }
        int mask = (0xFF << (8 - rest)) & 0xFF;
        return (bytes[full] & mask) == (network[full] & mask);
    }

    /**
     * an IPv4-mapped IPv6 address (::ffff:a.b.c.d) is its IPv4 address
     */
    private static byte[] unmapped(byte[] bytes) {
        if (bytes.length != 16) {
            return bytes;
        }
        for (int i = 0; i < 10; i++) {
            if (bytes[i] != 0) {
                return bytes;
            }
        }
        if (bytes[10] != (byte) 0xFF || bytes[11] != (byte) 0xFF) {
            return bytes;
        }
        return new byte[]{bytes[12], bytes[13], bytes[14], bytes[15]};
    }

    @Override
    public String toString() {
        return entry;
    }
}
