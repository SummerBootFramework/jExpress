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
package org.summerboot.jexpress.infra.grpc.server;

import com.google.protobuf.MessageLite;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import static org.summerboot.jexpress.infra.grpc.server.config.GrpcServerConfig.KEY_LOG_MAX_BODY_CHARS;

/**
 * REF284-NC4: the part of the messages of one call, in one direction, that the report of the call keeps. The report kept the text of every request message until the call ended: a client streaming call that
 * does not end, or a few large messages (the text of a protobuf bytes field is up to 4 times its size), used up the memory of the server.
 * <p>
 * The budget is a number of characters (gRpc.server.log.maxBodyChars):
 * <ul>
 * <li>{@link #firstMessages(int)} (the request): the messages are kept in the order they came, each of them whole (a secret that is cut in the middle escapes the masking of the log). The first message that does
 * not fit, and every message after it, is left out, so the log has no gap. The report says how many messages, and how many bytes, are left out.</li>
 * <li>{@link #lastMessage(int)} (the response): only the last message is kept, as the report always showed the last response of a call. It is left out when it does not fit.</li>
 * </ul>
 * A message that is larger than what is left is not rendered, the text of a protobuf message is not shorter than its size: it costs {@code getSerializedSize()}, not {@code toString()} of a message of up to
 * gRpc.server.channel.maxInboundMessageBytes. The size in bytes is counted for every message, kept or not: the protobuf size, the length of a CharSequence or of a byte[]; for any other type the length of
 * its text, as far as it is rendered.
 * <p>
 * The callbacks of a call run one after the other, but the service sends the response with its own thread and the report is written by another one: the methods are synchronized.
 */
final class BodyLogBudget {

    /**
     * the key of the budget of the response messages of a call, in the attributes of its SessionContext
     */
    static final String RESPONSE_ATTRIBUTE = BodyLogBudget.class.getName() + ".response";

    private final int maxChars;
    private final boolean keepLast;
    private final Function<Object, String> renderer;

    private final List<String> texts = new ArrayList<>(); // the request messages that fit
    private long keptChars; // the characters of texts, and the line break that the report adds after each of them
    private boolean full; // a request message did not fit: no later message is kept

    private String lastText; // the response message, null when it is left out
    private long lastBytes;

    private long messages;
    private long bytes;
    private long omittedMessages;
    private long omittedBytes;

    private BodyLogBudget(int maxChars, boolean keepLast, Function<Object, String> renderer) {
        this.maxChars = Math.max(0, maxChars);
        this.keepLast = keepLast;
        this.renderer = renderer;
    }

    /**
     * @param maxChars the characters of text that may be kept, 0 = none
     * @return the budget of the request messages of a call
     */
    static BodyLogBudget firstMessages(int maxChars) {
        return new BodyLogBudget(maxChars, false, String::valueOf);
    }

    /**
     * @param renderer the text of a message, the tests count its calls
     */
    static BodyLogBudget firstMessages(int maxChars, Function<Object, String> renderer) {
        return new BodyLogBudget(maxChars, false, renderer);
    }

    /**
     * @param maxChars the characters of text that may be kept, 0 = none
     * @return the budget of the response messages of a call
     */
    static BodyLogBudget lastMessage(int maxChars) {
        return new BodyLogBudget(maxChars, true, String::valueOf);
    }

    static BodyLogBudget lastMessage(int maxChars, Function<Object, String> renderer) {
        return new BodyLogBudget(maxChars, true, renderer);
    }

    synchronized void add(Object message) {
        if (message == null) {
            return;
        }
        messages++;
        long size = size(message);
        if (keepLast) {
            keepLast(message, size);
        } else {
            keepFirst(message, size);
        }
    }

    private void keepFirst(Object message, long size) {
        long room = maxChars - keptChars - 1; // the characters of the text that still fit, one of the budget is the line break after it
        if (full || room < 0 || size > room) {
            full = true;
            countOmitted(size);
            return;
        }
        String text = render(message);
        long counted = size >= 0 ? size : text == null ? 0 : text.length();
        bytes += counted;
        if (text == null || text.length() > room) {
            full = true;
            omittedMessages++;
            omittedBytes += counted;
            return;
        }
        texts.add(text);
        keptChars += text.length() + 1L;
    }

    private void keepLast(Object message, long size) {
        lastText = null;
        lastBytes = Math.max(size, 0);
        if (size >= 0) {
            bytes += size;
        }
        if (maxChars <= 0 || size > maxChars) {
            return;
        }
        String text = render(message);
        if (text == null) {
            return;
        }
        if (size < 0) {
            lastBytes = text.length();
            bytes += text.length();
        }
        if (text.length() <= maxChars) {
            lastText = text;
        }
    }

    private void countOmitted(long size) {
        omittedMessages++;
        if (size >= 0) {
            bytes += size;
            omittedBytes += size;
        }
    }

    private String render(Object message) {
        try {
            return renderer.apply(message);
        } catch (RuntimeException ex) {
            return null; // a message that cannot be rendered is left out of the report, the call is not affected
        }
    }

    private static long size(Object message) {
        if (message instanceof MessageLite m) {
            return m.getSerializedSize();
        }
        if (message instanceof CharSequence s) {
            return s.length();
        }
        if (message instanceof byte[] b) {
            return b.length;
        }
        return -1; // unknown
    }

    /**
     * @return the request messages that were kept, in the order they came
     */
    synchronized List<String> texts() {
        return new ArrayList<>(texts);
    }

    /**
     * @return the line of the report that says what was left out of the request messages, null if every message is kept
     */
    synchronized String omittedNote() {
        if (omittedMessages == 0) {
            return null;
        }
        return "...(" + omittedMessages + (omittedMessages == 1 ? " message, " : " messages, ") + omittedBytes + " bytes not logged, " + KEY_LOG_MAX_BODY_CHARS + "=" + maxChars + ")";
    }

    /**
     * @return the response body of the report: the last message, or what says it is left out, and for a call with more than one response message, the number of them
     */
    synchronized String responseLog() {
        if (messages == 0) {
            return "";
        }
        String text = lastText != null ? lastText : "(message of " + lastBytes + " bytes not logged, " + KEY_LOG_MAX_BODY_CHARS + "=" + maxChars + ")";
        if (messages > 1) {
            text = text + (text.endsWith("\n") ? "" : "\n") + "(the last of " + messages + " messages, " + bytes + " bytes in total)";
        }
        return text;
    }

    synchronized long messages() {
        return messages;
    }

    /**
     * @return the size of all the messages, kept or not
     */
    synchronized long bytes() {
        return bytes;
    }

    synchronized long omittedMessages() {
        return omittedMessages;
    }

    synchronized long omittedBytes() {
        return omittedBytes;
    }
}
