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
package org.summerboot.jexpress.util.concurrent;

import java.util.concurrent.Executor;
import java.util.concurrent.ThreadPoolExecutor;

/**
 * REF284-4: what the status reports of the servers (NIO, gRPC, HTTP client) show about the executor of their tasks, the same eight numbers for a {@link ThreadPoolExecutor} (the platform thread modes) and for a
 * {@link BoundedVirtualThreadExecutor}, so that a report does not depend on which of them it has.
 *
 * @param active    the tasks that run (hold a permit, for a virtual thread executor)
 * @param queue     the tasks that wait for a thread (a thread pool), or for a permit ({@link BoundedVirtualThreadExecutor.Overflow#WAIT})
 * @param pool      the threads that exist
 * @param core      the core size of a thread pool, 0 for a virtual thread executor: it has no core threads
 * @param max       the most threads of a thread pool, the limit of the tasks that run at the same time for a virtual thread executor
 * @param largest   the most threads that existed at the same time, the most tasks that ran at the same time for a virtual thread executor
 * @param task      the tasks that were accepted
 * @param completed the tasks that were completed
 */
public record ExecutorStatus(long active, long queue, long pool, long core, long max, long largest, long task, long completed) {

    public static final ExecutorStatus EMPTY = new ExecutorStatus(0, 0, 0, 0, 0, 0, 0, 0);

    /**
     * @param executor a thread pool, a {@link BoundedVirtualThreadExecutor}, or anything else (nothing is known about it: {@link #EMPTY})
     */
    public static ExecutorStatus of(Executor executor) {
        if (executor instanceof BoundedVirtualThreadExecutor virtualThreads) {
            return virtualThreads.status();
        }
        if (executor instanceof ThreadPoolExecutor tpe) {
            return new ExecutorStatus(tpe.getActiveCount(), tpe.getQueue().size(), tpe.getPoolSize(), tpe.getCorePoolSize(), tpe.getMaximumPoolSize(), tpe.getLargestPoolSize(), tpe.getTaskCount(), tpe.getCompletedTaskCount());
        }
        return EMPTY;
    }
}
