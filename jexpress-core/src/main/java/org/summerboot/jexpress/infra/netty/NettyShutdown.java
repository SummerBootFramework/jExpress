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
package org.summerboot.jexpress.infra.netty;

import io.netty.channel.group.ChannelGroup;
import io.netty.util.concurrent.EventExecutorGroup;
import io.netty.util.concurrent.Future;

import java.util.concurrent.TimeUnit;

/**
 * REF284-5: how the server stops the Netty parts of it (the listeners, the connections, the event loops, the handler executor): the times are in one place, and what is stopped together is waited for together.
 * See {@link NioServer#shutdown(long, long)} (REF284-M5).
 */
final class NettyShutdown {

    /**
     * the most time that an event executor group gives the tasks that it has queued (its quiet period is 0: it does not wait for new ones)
     */
    static final long GROUP_TASK_TIMEOUT_SECONDS = 5;

    /**
     * the most time that the caller waits for the groups that it stopped: a second more than the groups give their tasks
     */
    static final long GROUP_AWAIT_SECONDS = GROUP_TASK_TIMEOUT_SECONDS + 1;

    /**
     * the most time that the caller waits for the channels that it closed
     */
    static final long CLOSE_AWAIT_SECONDS = 5;

    private NettyShutdown() {
    }

    /**
     * asks a group to stop: what it has queued is run first. It says so on the console, the logs may be stopped already when the JVM exits.
     *
     * @param what  what the group is, for the message
     * @param group null, or stopped already: nothing is done
     * @return when the group has stopped, null when nothing was done; see {@link #await}
     */
    static Future<?> stop(String what, EventExecutorGroup group) {
        if (group == null || group.isShutdown()) {
            return null;
        }
        System.out.println(Thread.currentThread().getName() + ": shutdown " + what);
        return group.shutdownGracefully(0, GROUP_TASK_TIMEOUT_SECONDS, TimeUnit.SECONDS);
    }

    /**
     * waits for what {@link #stop} returned, with one time for all of them (they were stopped together, a time for each would wait for the same thing twice)
     *
     * @param futures the nulls are skipped
     */
    static void await(long timeout, TimeUnit unit, Future<?>... futures) {
        final long deadline = System.nanoTime() + unit.toNanos(timeout);
        for (Future<?> future : futures) {
            if (future != null) {
                future.awaitUninterruptibly(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
            }
        }
    }

    /**
     * closes the channels of a group together, and waits for them at most {@link #CLOSE_AWAIT_SECONDS}
     *
     * @param channels null, or empty: nothing is done
     */
    static void close(ChannelGroup channels) {
        if (channels != null && !channels.isEmpty()) {
            channels.close().awaitUninterruptibly(CLOSE_AWAIT_SECONDS, TimeUnit.SECONDS);
        }
    }
}
