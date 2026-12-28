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

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.StringJoiner;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * REF284-R3Minor4: the entries of a caller address filter ({@code nio.server.filter.CallerAddress.Whitelist} and {@code Blacklist}, the same keys of {@code gRpc.server}), parsed once, when the configuration
 * is loaded. An entry is of one kind, it is compared in one way:
 * <ul>
 * <li>an IP address ({@code 10.0.0.5}, {@code 2001:db8::1}, {@code [::1]}, {@code fe80::1%eth0}): the address of the connection is that address, whatever way it is written (see {@link IpRange});</li>
 * <li>a network in the CIDR notation ({@code 10.0.0.0/8}, {@code 2001:db8::/32}): the address of the connection is in it;</li>
 * <li>a host name ({@code api.example.com}): the name of the caller, that the option {@code HostName}, {@code AddrHostName} or {@code CanonicalHostName} looks up in the DNS, is that name, whatever the case;</li>
 * <li>{@code regex:<pattern>}: the pattern matches the whole text of the address that the option gives ({@code 10.0.0.5} with {@code HostAddress}, an IPv6 address in its full form
 * {@code 2001:db8:0:0:0:0:0:1}).</li>
 * </ul>
 * Anything else fails the load of the configuration, with the way to write it ({@code 1.2.3.*} is the network {@code 1.2.3.0/24}).
 * <p>
 * It was a set of texts, and every one of them was compared as it is and as a regex, found anywhere in the text of the address in a blacklist: the dot of a regex is any character, so the entry
 * {@code 1.2.3.4} blocked {@code 11.2.3.4} and {@code 1.2.3.45}, {@code [::1]} blocked every address that has a {@code 1} or a colon, and {@code 2001:db8::1} was never equal to the text of that address.
 * <p>
 * The addresses are in a hash map (a list of thousands of addresses costs one lookup), the networks and the regexes are compared one after the other. An instance does not change.
 */
public final class CallerAddressRules {

    /**
     * the prefix of an entry that is a regex
     */
    public static final String REGEX_PREFIX = "regex:";

    /**
     * no entry: a whitelist that lets every caller in, a blacklist that blocks nobody
     */
    public static final CallerAddressRules NONE = new CallerAddressRules(Map.of(), List.of(), Map.of(), List.of());

    /**
     * a host name: labels of letters, digits and hyphens; the last one begins with a letter (so 10.0.0 is not a host name); a dot at the end is allowed
     */
    private static final Pattern HOST_NAME = Pattern.compile("(?:[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?\\.)*[A-Za-z](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?\\.?");
    private static final int HOST_NAME_MAX_LENGTH = 253;
    private static final Pattern IPV4_PART = Pattern.compile("\\d{1,3}(?:\\.\\d{1,3}){0,2}");
    private static final Pattern REGEX_CHARACTERS = Pattern.compile("[\\\\^$*+?()\\[\\]{}|]");

    private record Key(byte[] bytes) {
        @Override
        public boolean equals(Object o) {
            return o instanceof Key other && Arrays.equals(bytes, other.bytes);
        }

        @Override
        public int hashCode() {
            return Arrays.hashCode(bytes);
        }

        @Override
        public String toString() {
            return Arrays.toString(bytes);
        }
    }

    private record Regex(String entry, Pattern pattern) {
    }

    private final Map<Key, String> addresses;
    private final List<IpRange> networks;
    private final Map<String, String> hostNames;
    private final List<Regex> regexes;

    private CallerAddressRules(Map<Key, String> addresses, List<IpRange> networks, Map<String, String> hostNames, List<Regex> regexes) {
        this.addresses = addresses;
        this.networks = networks;
        this.hostNames = hostNames;
        this.regexes = regexes;
    }

    /**
     * @param key     the key of the configuration, for the message of an entry that is not valid
     * @param entries the entries, a blank one is ignored
     * @return the entries by their kind, {@link #NONE} when there is none
     * @throws IllegalArgumentException an entry is not an IP address, a network, a host name or {@code regex:<pattern>}, a network has a prefix length that is not valid, a regex is not valid
     */
    public static CallerAddressRules parse(String key, Collection<String> entries) {
        if (entries == null || entries.isEmpty()) {
            return NONE;
        }
        Map<Key, String> addresses = new LinkedHashMap<>();
        List<IpRange> networks = new ArrayList<>();
        Map<String, String> hostNames = new LinkedHashMap<>();
        List<Regex> regexes = new ArrayList<>();
        for (String raw : entries) {
            if (raw == null || raw.isBlank()) {
                continue;
            }
            final String entry = raw.trim();
            if (entry.regionMatches(true, 0, REGEX_PREFIX, 0, REGEX_PREFIX.length())) {
                String pattern = entry.substring(REGEX_PREFIX.length()).trim();
                if (pattern.isEmpty()) {
                    throw new IllegalArgumentException(key + ": \"" + entry + "\" has no pattern after " + REGEX_PREFIX);
                }
                try {
                    regexes.add(new Regex(entry, Pattern.compile(pattern)));
                } catch (PatternSyntaxException ex) {
                    throw new IllegalArgumentException(key + ": \"" + entry + "\" is not a valid regex: " + ex.getDescription(), ex);
                }
                continue;
            }
            IpRange range;
            try {
                range = IpRange.parse(entry);
            } catch (IllegalArgumentException ex) {
                throw new IllegalArgumentException(key + ": " + ex.getMessage(), ex);
            }
            if (range != null) {
                if (range.isSingleAddress()) {
                    addresses.putIfAbsent(new Key(range.bytes()), entry);
                } else {
                    networks.add(range);
                }
                continue;
            }
            if (entry.length() <= HOST_NAME_MAX_LENGTH && HOST_NAME.matcher(entry).matches()) {
                hostNames.putIfAbsent(name(entry), entry);
                continue;
            }
            throw new IllegalArgumentException(key + ": \"" + entry + "\" is not an IP address (10.0.0.5, 2001:db8::1), a network (10.0.0.0/8, 2001:db8::/32), a host name (api.example.com) or a regex ("
                    + REGEX_PREFIX + "<pattern>, it must match the whole address)" + hint(entry));
        }
        if (addresses.isEmpty() && networks.isEmpty() && hostNames.isEmpty() && regexes.isEmpty()) {
            return NONE;
        }
        return new CallerAddressRules(Collections.unmodifiableMap(addresses), List.copyOf(networks), Collections.unmodifiableMap(hostNames), List.copyOf(regexes));
    }

    /**
     * @return what the entry that is not valid was meant to be: the old way to write an address, a network or a regex
     */
    private static String hint(String entry) {
        String plain = entry.replace("\\.", ".");
        if (plain.startsWith("^")) {
            plain = plain.substring(1);
        }
        if (plain.endsWith("$")) {
            plain = plain.substring(0, plain.length() - 1);
        }
        while (plain.endsWith("*")) {
            plain = plain.substring(0, plain.length() - (plain.endsWith(".*") ? 2 : 1));
        }
        if (plain.endsWith(".")) {
            plain = plain.substring(0, plain.length() - 1);
        }
        try {
            if (IpRange.parse(plain) != null) {
                return ", write it as it is: " + plain;
            }
        } catch (IllegalArgumentException ex) {
            // not that either
        }
        if (IPV4_PART.matcher(plain).matches()) {
            String[] parts = plain.split("\\.");
            boolean octets = true;
            for (String part : parts) {
                octets &= Integer.parseInt(part) <= 255;
            }
            if (octets) {
                StringBuilder network = new StringBuilder(plain);
                for (int i = parts.length; i < 4; i++) {
                    network.append(".0");
                }
                return ", a part of the IPv4 addresses is a network: " + network.append('/').append(parts.length * 8);
            }
        }
        if (REGEX_CHARACTERS.matcher(entry).find()) {
            return ", a regex is written " + REGEX_PREFIX + entry + " and it must match the whole address";
        }
        return "";
    }

    private static String name(String hostName) {
        String name = hostName.endsWith(".") ? hostName.substring(0, hostName.length() - 1) : hostName;
        return name.toLowerCase(Locale.ROOT);
    }

    public boolean isEmpty() {
        return size() == 0;
    }

    public int size() {
        return addresses.size() + networks.size() + hostNames.size() + regexes.size();
    }

    /**
     * @return true when there are host names or regexes: they are compared with the text of the address, the name of the caller for a lookup option
     */
    public boolean hasTextEntries() {
        return !hostNames.isEmpty() || !regexes.isEmpty();
    }

    /**
     * @return the entry, an address or a network, that the address is, or is in; null when there is none (and when the address is null)
     */
    public String matchAddress(InetAddress address) {
        if (address == null || (addresses.isEmpty() && networks.isEmpty())) {
            return null;
        }
        byte[] key = IpRange.key(address);
        String entry = addresses.get(new Key(key));
        if (entry != null) {
            return entry;
        }
        for (IpRange network : networks) {
            if (network.contains(key)) {
                return network.toString();
            }
        }
        return null;
    }

    /**
     * @param text the text of the address that the option gives, the name of the caller for a lookup option
     * @return the entry, a host name or a regex, that the text matches; null when there is none
     */
    public String matchText(String text) {
        if (text == null) {
            return null;
        }
        if (!hostNames.isEmpty()) {
            String entry = hostNames.get(name(text));
            if (entry != null) {
                return entry;
            }
        }
        for (Regex regex : regexes) {
            if (regex.pattern().matcher(text).matches()) {
                return regex.entry();
            }
        }
        return null;
    }

    /**
     * @param key       the key of the entries, for the message
     * @param optionKey the key of the option, for the message
     * @throws IllegalArgumentException there is a host name, and the option does not look up the name of the caller: it would never match
     */
    public void requireLookup(String key, String optionKey, GeoIpUtil.CallerAddressFilterOption option) {
        if (!hostNames.isEmpty() && (option == null || !option.isLookup())) {
            throw new IllegalArgumentException(key + ": the host name \"" + hostNames.values().iterator().next() + "\" is compared with the name of the caller, " + optionKey
                    + " must be HostName, AddrHostName or CanonicalHostName (it is " + option + ")");
        }
    }

    /**
     * @return how many entries of each kind, for the log of the load
     */
    public String summary() {
        return count(addresses.size(), "address", "addresses") + ", " + count(networks.size(), "network", "networks") + ", " + count(hostNames.size(), "host name", "host names") + ", "
                + count(regexes.size(), "regex", "regexes");
    }

    private static String count(int n, String one, String many) {
        return n + " " + (n == 1 ? one : many);
    }

    /**
     * @return every entry with its kind
     */
    @Override
    public String toString() {
        StringJoiner sj = new StringJoiner(", ", "[", "]");
        addresses.values().forEach(e -> sj.add(e + " (address)"));
        networks.forEach(e -> sj.add(e + " (network)"));
        hostNames.values().forEach(e -> sj.add(e + " (host name)"));
        regexes.forEach(e -> sj.add(e.entry() + " (regex)"));
        return sj.toString();
    }
}
