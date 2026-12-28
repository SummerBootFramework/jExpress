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

package org.summerboot.jexpress.api.grpc;

import io.grpc.Context;
import io.grpc.Metadata;
import org.summerboot.jexpress.api.auth.Caller;
import org.summerboot.jexpress.api.common.SessionContext;

import java.net.SocketAddress;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public interface GrpcConstants {
    /**
     * gRPC session context, set by `GrpcServerInterceptor` and used by `GrpcServerCallHandler` and `GrpcServerCallListener`.
     * <p>
     * The session context is created by `GrpcServerInterceptor` and stored in the gRPC `Context`. It is used to store information about the current session, such as the caller's identity and other relevant data. The session context is accessible throughout the lifecycle of the gRPC call, allowing different components of the gRPC framework to access and modify session-related information as needed.
     */
    Context.Key<SessionContext> SessionContext = Context.key("SessionContext");

    /**
     * caller remote address
     */
    Context.Key<SocketAddress> GrpcCallerAddr = Context.key("addr");

    /**
     * gRPC JWT verification result
     */
    Context.Key<String> GrpcCallerId = Context.key("uid");

    /**
     * gRPC JWT verification result
     */
    Context.Key<Caller> GrpcCaller = Context.key("caller");

    Metadata.Key<String> Authorization = Metadata.Key.of("Authorization", Metadata.ASCII_STRING_MARSHALLER);

    String BEARER_TYPE = "Bearer";

}
