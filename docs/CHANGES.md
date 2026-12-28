## 📅 CHANGES

## 📌 TODO (post-quantum, waiting for ecosystem/standards)

- [ ] **PQC TLS certificates / server identity (ML-DSA)**: TLS certificates are still classical (RSA/EC). Blocked by JDK ML-DSA certificate support in the TLS stack and CA/client
  ecosystem. Until then
  keep RSA >= 3072 / EC >= P-384 (`SslUtil.warnQuantumVulnerableKeys` warns). Key exchange is already post-quantum (`X25519MLKEM768`).
- [ ] **JWT ML-DSA `alg` identifiers**: `MlDsaJwsAlgorithm` uses names from an IETF draft that is not a final RFC, so tokens may not interoperate with other implementations. Use
  ML-DSA JWTs only
  between jExpress services; re-check the names and keep the old ones accepted once the RFC is published.

## Version 2.8.4 (unreleased)

## ⚠️ BREAKING CHANGES in 2.8.4 - read before upgrading

- **JWT keys of the auth cfg file (`cfg_auth.properties`) are renamed, named by role (REF284-1)**: `jwt.sign.*` is about the tokens issued by this service, `jwt.self.parse.*` about the tokens of this
  service itself (no `iss`, or `iss` = `jwt.issuer`), `jwt.all.parse.*` about every parsed token, also those of other issuers. The old keys are **not read any more**:

| 2.8.3 and earlier          | 2.8.4                                 |
|----------------------------|---------------------------------------|
| `jwt.ttl.minutes`          | `jwt.sign.ttl.minutes`                |
| `jwt.audience`             | `jwt.sign.audience`                   |
| `jwt.parse.maxTtl.minutes` | `jwt.all.parse.maxTtl.minutes`        |
| `jwt.copyAudToGroupsClaim` | `jwt.self.parse.copyAudToGroupsClaim` |
| `jwt.filter.by`            | `jwt.all.parse.filter.by`             |
| `jwt.filter.Whitelist`     | `jwt.all.parse.filter.Whitelist`      |
| `jwt.filter.Blacklist`     | `jwt.all.parse.filter.Blacklist`      |

**An old key in your cfg file is ignored silently** (no error, no warning): the lifetime of the issued tokens (`1440` minutes), the lifetime limit (`21600` minutes), the `aud` (the value of
`jwt.issuer`) and the groups switch (`false`) fall back to their defaults, and the JWT filter is off. Rename the keys when you upgrade, and **before** you run `-format`: it writes only the keys that
are known now, so it drops the old ones (the old file is kept as `*.bk`). `JwtClaims.CONFIG_KEY` is `jwt.all.parse.maxTtl.minutes` now, the other keys (`jwt.issuer`, `jwt.groupsClaim`, ...) are
unchanged.

- **API (source incompatible)**: `AuthConfig.getJwtAudience()` is `getJwtSignAudience()` and returns a `Set<String>` (never null, empty if `jwt.sign.audience` and `jwt.issuer` are both blank), the new
  `getJwtSelfParseAudience()` is the accepted one; the `selfAudience` parameter of the constructor and of the `create(...)` methods of `MultiIssuerJwtAgent` is a `Set<String>` (blank values are
  ignored,
  null or empty = not checked). An override of `Authenticator.toJwt` that wrote `AuthConfig.cfg.getJwtAudience()` as `aud` must pass `getJwtSignAudience()` to `JwtClaimsBuilder.audience(...)`.
  `getJwtTTLMinutes()` and `getJwtAcceptedMaxTtlMinutes()` keep their names.

- **The business executors of the mode `VirtualThread` are not thread pools any more (REF284-4)**: `nio.server.BizExecutor.mode=VirtualThread` (default) and `gRpc.server.BizExecutor.mode=VirtualThread` start
  one virtual thread for every request or call, and a `Semaphore` limits how many of them run at the same time (`BoundedVirtualThreadExecutor`). The limit is the larger of `CoreSize` and `MaxSize`
  (`0` and `0` = `10000`). `QueueSize`, `KeepAliveSeconds`, `prestartAllCoreThreads` and `allowCoreThreadTimeOut` are **not used** in this mode: there is no waiting list, a request above the limit is `429` at
  once (a `CoreSize` above 0 used to give a waiting list of `QueueSize` requests). **A cfg file without `BizExecutor.CoreSize` and `MaxSize` has the limit `10000` now** (it was a pool of processors x 2 + 1
  workers and a waiting list of `1000`; REF284-C2 had listed it as unchanged). The modes `CPU`, `IO` and `Mixed` keep their thread pool and all its keys.
- **API (source incompatible, REF284-4)**: `NioConfig.getBizExecutor()`, `GrpcServerConfig.getBizExecutor()` and `HttpClientConfig.getResponseCallbackTpe()` return an `ExecutorService` (they returned a
  `ThreadPoolExecutor`: the `BoundedVirtualThreadExecutor` of the mode `VirtualThread` is not one; use `ExecutorStatus.of(executor)` for the numbers of a pool); the `GrpcServer` constructors and `report(...)`
  take an `ExecutorService`; `BackOffice.tpe` and `BootCacheRedisImpl.tpe` have the new types. `BootConfig.buildThreadPoolExecutor` is for the platform modes only, `ThreadingMode.VirtualThread` is an
  `IllegalArgumentException` (it was a pool that was given the factory of virtual threads), and its one-argument overload `buildThreadPoolExecutor(String)` is removed: use the new
  `BootConfig.buildExecutor(...)`.
- **The Netty acceptor and worker threads are always platform threads (REF284-4)**: the options `nio.server.EventLoopGroup.Acceptor.useVirtualThread` and `nio.server.EventLoopGroup.Worker.useVirtualThread`
  (both `false` by default) are removed, and so are `NioConfig.isNioEventLoopGroupAcceptorUseVirtualThread()` and `isNioEventLoopGroupWorkerUseVirtualThread()` (source incompatible). **A key of them in your cfg
  file is ignored silently**: a service that had set one to `true` runs that event loop group on platform threads now (an event loop waits in a native `select` / `epoll_wait` call that pins the carrier
  thread of a virtual thread, so it was never a setup that is supported). `nio.server.EventLoopGroup.AcceptorSize` and `WorkerSize` are unchanged. Remove the two keys from your cfg file when you upgrade, `-format`
  drops them (the old file is kept as `*.bk`).

- **Limits that are on by default (REF284-C2, REF284-C3, REF284-C4, REF284-M1, REF284-M2, REF284-M3, REF284-M5, REF284-M6, REF284-M7, REF284-M8, REF284-R3Minor7)**: a server that is overloaded or attacked now refuses instead of piling up. Read the entries below before you upgrade a service that
  has a lot of connections, a lot of slow clients or a lot of requests at the same time:

| What                                                              | Default 2.8.4 (key of the cfg file)                                 | Before                                    |
|-------------------------------------------------------------------|---------------------------------------------------------------------|-------------------------------------------|
| requests processed at the same time (`VirtualThread`, `CoreSize=0`) | `10000`, more get `429` (`nio.server.BizExecutor.MaxSize`, gRPC `gRpc.server.BizExecutor.MaxSize`) | unlimited, an idle thread per request     |
| open connections of the server                                    | `10000` (`nio.server.MaxConnections`, `0` = unlimited)              | unlimited                                 |
| a client that does not read what the server writes                | closed when it takes nothing for `30` s, then when it reads slower than `10240` bytes per second, whatever the size of the response (`nio.server.ResponseWriteTimeoutSeconds`, `ResponseWriteMinBytesPerSecond`) | kept as long as it made progress |
| pipelined requests of a connection                                | served one at a time, in order, `16` may wait (`nio.server.HttpPipeliningMaxQueued`) | processed at the same time, answered out of order |
| a multipart upload pipelined behind a request that is not answered yet | refused: the connection is closed after the responses that are owed, the client retries the upload | answered at once, before the responses of the requests that were sent first |
| the Redis of the one-time token of a WebSocket handshake does not answer | `503` at once, one call and no retry; a call waits at most `2000` ms for a connection of the pool (`redis.Pool.MaxWait.Millis`, negative = for ever) | 6 attempts with `500` ms between them (3 s and more), a missing master was `401`, a call waited for ever for one of the 8 connections |
| TLS handshake                                                     | computed by its own threads, `10` s (`nio.server.ssl.HandshakeTimeoutSeconds`, was ignored) | on the event loop, `10` s of Netty |
| address filter `nio.server.filter.CallerAddress.*`                | also applied when the connection is accepted: its address and network entries always, its host name and `regex:` entries when the option needs no DNS lookup (REF284-R3Minor4) | after the handshake and the decoding |
| file upload handlers and `@Service(type = Business)` handlers     | run on `64` handler executors (`nio.server.HandlerExecutor.Size`, `0` = the event loop)      | on the event loop                         |
| uploads in progress, value of a form field of an upload           | `100` (`nio.server.webserver.upload.MaxConcurrent`), `429`; `1048576` bytes (`...MaxAttributeBytes`), `413` | unlimited                  |
| uploads in progress of one caller (tenant and uid)                | `10` (`nio.server.webserver.upload.MaxConcurrentPerCaller`, `0` = unlimited), `429` (REF284-R3Minor7) | only the limit of all the uploads |
| a WebSocket whose peer is quiet, connections of one caller        | Ping after `60` s, closed after `120` s without a read (`nio.server.WebSocket.IdleTimeoutSeconds`); `20` per caller (`nio.server.WebSocket.MaxConnectionsPerUser`), `429` | never closed by the server; unlimited |
| the JVM is asked to stop (SIGTERM)                                | the ping answers `503` (gRPC: `UNAVAILABLE`), the requests and the gRPC calls in progress are answered, at most `30` s (`shutdown.TimeoutSeconds` of `boot.conf`, REF284-R3M1) | the HTTP connections were reset, the gRPC calls were cut after `5` s |
| an exception of a connection that no handler handled              | the connection is closed, one log line per second without the stack trace | logged with the whole stack trace, the connection stayed open |
| a request that failed to decode, a request that asks for the end of the connection | the answer has `Connection: close` and the connection is closed | `keep-alive` after a failed request, no `Connection: close` header |

  `nio.server.MaxConnectionsPerAddress` is `0` (unlimited): set it when clients connect directly, not behind a load balancer or a NAT.

- **The shutdown of the process takes longer, in phases (REF284-R3M1, REF284-R3M4)**: when the JVM is asked to stop, the HTTP and gRPC servers first answer the requests and the calls in progress (at most
  `shutdown.TimeoutSeconds` of `boot.conf`, default `30` s), then the application is told, then the executors, the clients, the resources of the configurations and Log4j are closed (each phase has a time limit). The
  JVM exits at most `shutdown.DelaySeconds + shutdown.TimeoutSeconds + 55` s after it was asked to stop. **In Kubernetes keep `terminationGracePeriodSeconds` above `DelaySeconds + TimeoutSeconds + 15`** (the default
  `30` kills the pod before the resources are closed). `GrpcServer.shutdown()` waits up to `shutdown.TimeoutSeconds` for the calls in progress (it was `5` s) and cancels them then. The framework turns the shutdown
  hook of Log4j off (`log4j2.shutdownHookEnabled=false`, unless the command line sets it). See the entry REF284-R3M1 below.

- **The entries of the caller address filter have a kind (REF284-R3Minor4)**: an entry of `nio.server.filter.CallerAddress.Whitelist` / `Blacklist` (and of `gRpc.server.filter.CallerAddress.*`) is an IP
  address, a network in the CIDR notation, a host name or `regex:<pattern>`, and it is compared in that one way. Every entry was compared as it is and as a regex, found anywhere in the address in a blacklist: the
  blacklist entry `1.2.3.4` also blocked `11.2.3.4` and `1.2.3.45`. **An entry that is none of these stops the start** (the message has the way to write it): rewrite the regexes of your cfg files when you
  upgrade.

| 2.8.3 and earlier (cfg file)                                       | 2.8.4                                                                                              |
|--------------------------------------------------------------------|----------------------------------------------------------------------------------------------------|
| `192\\.168\\.1\\..*` (whitelist), `192\\.168\\.2\\.` (blacklist)   | `192.168.1.0/24`, `192.168.2.0/24`; or `regex:192\\.168\\.1\\..*` (a regex matches the whole address, in the blacklist too) |
| `10.0.0.*`                                                         | `10.0.0.0/24`                                                                                      |
| `10\\.1\\.1\\.40`                                                  | `10.1.1.40` (that address only)                                                                    |
| `.*evil.*`                                                         | `regex:.*evil.*`                                                                                   |
| `api.example.com` (a regex: a dot was any character)               | `api.example.com`, the name of the caller whatever the case; it needs the option `HostName`, `AddrHostName` or `CanonicalHostName`, otherwise the start fails |

  A regex can not have a comma (it separates the entries). With the option `HostName`, `AddrHostName` or `CanonicalHostName` the address and network entries now refuse a connection when it is accepted
  (before the TLS handshake). API (source incompatible): `GeoIpUtil.callerAddressFilter(...)` takes `CallerAddressRules` (`CallerAddressRules.parse(key, entries)`) instead of `Set<String>`. The request filter
  (`nio.server.filter.Request.*`) and the JWT filters are not changed. See the entry REF284-R3Minor4 below.

- **A `byte[]` answer has the content type of the context (REF284-R3Minor6)**: a JAX-RS method that returns a `byte[]` is answered with the content type that it set on the context (`context.contentType(...)`),
  it was always `application/octet-stream`.

- **The reload of the config of a client (REF284-R3Minor2)**: two config files of gRPC clients with `gRpc.client.LoadBalancing.servers` and the same `gRpc.client.LoadBalancing.scheme` (the default is `grpc`)
  **fail to load**: gRPC sent the calls of both to the servers of one of them. Give each one its own scheme. The `HttpClient` that a reload replaces is closed when its requests are done (after `5` s at least,
  `120` s at most): an application that keeps the client of `HttpClientConfig.getHttpClient()` gets a closed one, read it for every request. A gRPC client that is not connected is not connected by a reload any
  more. API (source incompatible): `GrpcClientConfig.getPriority()` is removed. See the entry REF284-R3Minor2 below.

### REF284-1: the JWT keys are named by role, the `aud` of the issued tokens and the `aud` that this service accepts are separate settings, both are lists

- `jwt.audience` (REF283-18.6) was both the `aud` that `BootAuthenticator.toJwt` writes into every issued token and the `aud` that `MultiIssuerJwtAgent.parse` requires in an own token (no `iss`,
  or `iss` = `jwt.issuer`), so a service that issues tokens for other services (`aud` = the recipients) and is itself addressed by another `aud` could not be configured.
- `jwt.sign.audience` (was `jwt.audience`, CSV, one value is still valid, a value that contains a comma is split): `toJwt` writes every value into `aud`. Default: the value of `jwt.issuer`.
- New `jwt.self.parse.audience` (CSV, section 2. JWT): the `aud` values that this service accepts, the `aud` of an own token must contain at least one of them. Default: the value of
  `jwt.sign.audience`, so a cfg file of 2.8.3 behaves as before once its keys are renamed. A warning is logged at startup if `jwt.sign.audience` and `jwt.self.parse.audience` have no value in common
  (this service would reject the tokens it issues itself). Example: `jwt.sign.audience=orders-api, users-api` and `jwt.self.parse.audience=auth-service`.
- The `aud` of the tokens of other issuers is still the `audience` of their channel in `jwt.issuers.file`, `jwt.self.parse.*` is only about the own tokens.
- `jwt.all.parse.filter.by` / `.Whitelist` / `.Blacklist` (were `jwt.filter.*`) are `all`: `BootAuthenticator.verifyToken` filters a claim of every token that is accepted (the own tokens and those of
  other
  issuers) when a request is authenticated (HTTP, gRPC, WebSocket one-time token), not when a token is issued or logged out. A blank `jwt.all.parse.filter.by` = no filter (the lists are ignored). The
  behavior
  is unchanged, only the names and the documentation.
- `jwt.self.parse.copyAudToGroupsClaim` (was `jwt.copyAudToGroupsClaim`, REF283-14) is `self.parse`: `fromJwt` reads the groups from `aud` only of the own tokens, never of the tokens of other issuers.
  The behavior is unchanged, only the name.

### REF284-2: `jwt.all.parse.filter.by` can also filter a parameter of the JOSE header

- `jwt.all.parse.filter.by=header.<name>` selects a parameter of the JWS header (`header.kid`, `header.typ`, `header.alg`, `header.cty`, ...), `jwt.all.parse.filter.Whitelist` and `.Blacklist` are
  applied to its
  value like they are to a claim (a value that is not a string is filtered as its text, a token without the parameter as the text `null`). Example: `jwt.all.parse.filter.by=header.kid` and
  `jwt.all.parse.filter.Blacklist=old-key-2025, compromised-.*`.
- Every other value is still a claim, so the existing settings do not change (a claim whose name starts with `header.` can not be filtered any more). The prefix is explicit on purpose: a claim with
  the name of a
  header parameter (`typ` is a claim of Keycloak tokens), or a claim `kid` that the signer of a compromised key adds, must not take the place of the header value.
- The header is read from the token after the `JwtAgent` has accepted it (the signature covers it), new `JwtHeader.parse(token)`. A header with duplicate parameter names is rejected as an invalid
  token (RFC 7515 4), otherwise two parsers could read different values of the same token (the first `kid` or the last one). `BootAuthenticator.verifyToken` calls the new overridable
  `filterJwt(claims, token)`.

### REF284-3: `jwt.all.parse.filter.*` checks the values of a list one by one (`aud`, `groups`, ...)

- A claim or header parameter that is a list (`aud`, `groups`, `crit`, ...) was filtered as its text, `[a, b]`: the whitelist had to match that whole text, so the order of the values mattered, a list
  of unordered
  values had no stable text, and "contains this value" could not be written. Now every value is checked on its own, whatever the order:
    - **whitelist**: at least one value must be whitelisted, the other values are not checked against it (a token for `orders-api` and `users-api` passes the whitelist `orders-api`).
    - **blacklist**: the token is blocked when any value is blacklisted, also a value that is whitelisted.
    - A value that is not a list, and a list of one value, behave exactly as before. A token without the attribute, or with an empty list, is still filtered as the text `null`.
- Behavior change: an entry that was written for the text of a list (`\[orders-api\]`) does not match any more, write the value (`orders-api`).
- New overload `SecurityUtil.whitelistbalcklistilter(String memo, Collection<String> targets, Set<String> whiteList, Set<String> blackList)`, used by `BootAuthenticator.filterJwt`. The filters of the
  caller
  address and of the request (NioServer, gRPC) check one string and are unchanged.

### REF284-4: a virtual thread per task and a `Semaphore` for the limit, not a thread pool that is given the factory of virtual threads

- The anti-pattern: `new ThreadPoolExecutor(core, max, keepAlive, unit, queue, Thread.ofVirtual().factory(), handler)`. A pool exists to reuse threads that are expensive to create, a virtual thread is cheap and
  is not reused: the pool only added a waiting list, a keep alive time, workers that stayed behind (the idle thread of every request of REF284-C2) and three sizes (`CoreSize`, `MaxSize`, `QueueSize`) for what one
  number says, how many tasks run at the same time.
- New `org.summerboot.jexpress.util.concurrent.BoundedVirtualThreadExecutor` (an `ExecutorService`, so `Future`, `CompletableFuture`, `shutdown()`, `shutdownNow()`, `awaitTermination()` and `close()` work as before):
  the threads come from `Executors.newThreadPerTaskExecutor(...)` (named virtual threads, the JDK keeps track of them for the shutdown), the limit is the number of permits of a `Semaphore`. The permit is released in a
  `finally` whatever the task does, and also when the thread can not be started (the executor was shut down between the check and the start). `Overflow.REJECT`: the caller takes the permit with a
  non-blocking `tryAcquire()`, a task above the limit is a `RejectedExecutionException` at once and no thread is created for it. `Overflow.WAIT`: the virtual thread of the task waits in `acquire()` (an
  `InterruptedException` restores the interrupt status and drops the task), the caller never waits and nothing is rejected. `setMaxConcurrency` changes the limit while tasks run (a reload), `status()` gives the
  numbers for the QPS reports (`ExecutorStatus`). The `synchronized` blocks of the framework are unchanged (JDK 25 does not pin the carrier thread for them).
- Where it is used (the permits are the larger of `CoreSize` and `MaxSize`, `0` = `BootConfig.DEFAULT_VIRTUAL_THREAD_MAX_SIZE` = `10000`; new `BootConfig.buildExecutor(...)` builds it, and a reload changes the limit of
  the same executor):

| Executor                                                                | Limit (key)                                              | Above the limit                                |
|-------------------------------------------------------------------------|----------------------------------------------------------|------------------------------------------------|
| NioServer business executor (`nio.server.BizExecutor.*`)                | `10000` (`MaxSize`)                                      | `REJECT`: `429` on the event loop              |
| GrpcServer (`gRpc.server.BizExecutor.*`)                                | `10000` (`MaxSize`)                                      | `REJECT`: the call is reset (see below)        |
| BackOffice (`backoffice.executor.*`)                                    | `32` (`backoffice.executor.MaxSize`)                     | `WAIT`: the task waits for a permit            |
| callbacks of the HTTP client (`HttpClient.responseCallback.executor.*`, off by default) | unlimited (`MaxSize`)                         | `WAIT`                                         |
| single-flight tasks of the Redis failover (`BootCacheRedisImpl`)        | `1`                                                      | `REJECT`                                       |

  The modes `CPU`, `IO` and `Mixed` keep their thread pool of platform threads, with the queue, the keep alive time and the rejection handler that such a pool needs. Not changed because they are not a pool of
  virtual threads: the TLS handshake pool of `NioChannelInitializer` (CPU bound work on platform threads), the handler executor (`DefaultEventExecutorGroup`, one thread per connection keeps the events in
  order), `ConcurrentUtil` (already one virtual thread per task) and the serial executor of the QPS statistics.
- The Netty event loops: the acceptor and worker threads of `NioServer` are always platform threads (`Netty-HTTP.Boss-<n>-pt-<m>`, `Netty-HTTP.Worker-<n>-pt-<m>`), the two options that ran them on virtual
  threads are removed (BREAKING CHANGES). An event loop waits in a native `select` / `epoll_wait` call, which pins the carrier thread of a virtual thread, and the `2N+1` worker loops are more than the
  carriers there are (as many as processors by default): they would also take the carriers away from the virtual threads of the requests. The handler executor (`nio.server.HandlerExecutor.Size`) is not an
  I/O event loop: its single-thread executors wait on a queue, not in a native call, so they stay on virtual threads. Test: `NioServerTransportSmokeTest.theAcceptorAndWorkerThreadsAreAlwaysPlatformThreads`
  (every loop of the boss and worker groups of the real server and the thread that reads a real request, on every transport of the host; it fails when either thread factory builds virtual threads),
  `NioConfigLimitsTest` (a cfg file of an earlier version that has the two keys still loads) and `ConfigTemplateKeysTest` (the keys are not in the generated cfg file).
- One name for one setting: the two servers, `backoffice` and the HTTP client have the same key, and the same Java name, for the same thing.
  - The executors of `nio.server`, `gRpc.server`, `backoffice` and the response callback of the HTTP client have the same keys after their prefix (`nio.server.BizExecutor`, `gRpc.server.BizExecutor`,
    `backoffice.executor`, `HttpClient.responseCallback.executor`): `mode`, `CoreSize`, `MaxSize`, `QueueSize`, `KeepAliveSeconds`, `prestartAllCoreThreads` and `allowCoreThreadTimeOut`, in this order in the
    generated cfg file, and the same description of the `mode` (a constant of `BootConfig`). `nio.server` and `gRpc.server` have the same defaults too: `QueueSize` `1000`, `KeepAliveSeconds` `60`, and a limit of
    `10000` when `CoreSize` and `MaxSize` are not set.
  - Their Java names are the same: `tpeThreadingMode`, `tpeCore`, `tpeMax`, `tpeQueue`, `tpeKeepAliveSeconds` (an `int`), `tpePrestartAllCoreThreads`, `tpeAllowCoreThreadTimeOut`, and `getBizExecutor()` for the executor
    of `NioConfig` and `GrpcServerConfig`.
  - What `nio.server` and `gRpc.server` have in common is named alike: `filter.CallerAddress.option`, `filter.CallerAddress.Whitelist`, `filter.CallerAddress.Blacklist` (`callerAddressFilterOption`, ...), and
    `idleEventMonitor.thresholdSeconds` (`idleThresholdSeconds`; the same name after the prefix in the two servers and the two clients).
  - A time is in `...Seconds` or `...Ms`, never `.second` or `Sec`: `nio.server.ssl.HandshakeTimeoutSeconds`, `nio.server.ssl.SessionTimeoutSeconds`,
    `BizExecutor.KeepAliveSeconds`, `nio.server.BizExecutor.RejectedRetryAfterSeconds`. The `mode` of the response callback of the HTTP client is `HttpClient.responseCallback.executor.mode` (the prefix `HttpClient.`
    was missing).
  - Test: `ConfigTemplateKeysTest` (`everyExecutorOfTheFrameworkHasTheSameKeys`, `theSettingsThatNioAndGrpcServerShareHaveTheSameKeys`, `theTimesOfTheServersAreInSecondsOrMilliseconds`: they fail when a key goes back
    to another name), `GrpcServerConfigExecutorTest` and `NioConfigLimitsTest` (the keys are read, also those of the thread pool of the platform modes).
- The request on the event loop (`NioServerHttpRequestHandler`): nothing blocks. The limit is looked at first (`isSaturated()`, no permit, no wait): a request that is going to be rejected is answered before its
  body is decoded (a flood of large rejected requests used to cost a UTF-8 decoding of every body on the event loop). `execute()` is the authority, it takes the permit with `tryAcquire()` and creates the
  thread only when it has it. The `429` is built and written on the event loop, it has `Content-Length`, `Content-Type`, and `Retry-After: 1` (new `nio.server.BizExecutor.RejectedRetryAfterSeconds`, `0` = none), and
  the connection is closed after it when the request is not keep-alive or when the new `nio.server.BizExecutor.RejectedCloseConnection` is `true` (overload protection; default `false`: a reconnect, with its
  TLS handshake, costs the overloaded server more than a `429` does). The virtual thread writes its answer with `ctx.writeAndFlush`, Netty runs the write on the event loop of the channel.
- The `ByteBuf` of the request (the handler extends `SimpleChannelInboundHandler` with `autoRelease=false`): everything that the task needs is copied to the heap (the body as a `String`, the headers object, the
  decoder result) and the request is released once, in a `finally`, before anything is handed to another thread. So there is nothing to `retain()` for the virtual thread and nothing to release in it, and the
  `429` paths (before the executor, rejected by it, the executor shut down, a thread that can not be started) have nothing left to release. **Fixed in passing**: an exception while the request was copied
  (the release was after the copy, not in a `finally`) left the direct memory of the request behind. Before, `req.decoderResult()` was also read by the business thread after the release.
- **Fixed in passing**: the answers to an error that the framework builds (`NioHttpUtil.sendResponse`: `400`, `403`, `404`, `429`, `500`, ...) had a JSON or XML body and no `Content-Type`
  (`SessionContext.response(String)` resets the content type that had been set just before). They have it now, `application/json`, or `application/xml` for a client that accepts XML.
- gRPC: the executor of the server is the one that `GrpcServerConfig` builds, it is held by the running server, so a reload changes its limit in place and a change of the mode needs a restart (a warning is
  logged). What a client sees is the one of REF284-C2: `INTERNAL`, the call is reset at once. The limit counts the tasks of the executor, a call whose next event finds no free permit is reset too, as it was
  with the pool that had no free worker and no free place in its queue.
- Test: `BoundedVirtualThreadExecutorTest` (23: limit, `REJECT` never blocks the caller, the permit comes back when a task throws and when a thread can not be started, `WAIT`, shutdown, `Future`s, the limit
  changes while tasks run, 16 callers), `BootConfigThreadPoolTest` (16), `NioConfigLimitsTest`, `GrpcServerConfigExecutorTest` (7), `GrpcServerExecutorLimitTest` (a real `GrpcServer` and a real connection: with a limit of 2 the
  third call is `INTERNAL` at once while the first two run, 20 more are rejected and the call that runs is not touched, the permits come back), `NioServerHttpRequestHandlerByteBufTest` (10, `EmbeddedChannel`,
  `refCnt()` of a pooled direct buffer on every path: rejected before the executor, rejected by it, executor shut down, handed over, a thread that can not be started, an exception while the request is copied; the
  headers of the `429` and the close policy) and `NioServerHttpRequestHandlerLimitsTest` (real sockets: a keep-alive connection serves the next request after a `429`, the close policy). Without the permit
  release the executor tests and the socket tests fail, without the `finally` of the request the test of the exception fails, without the look at the limit the test of the early `429` fails.

### 🐛 REF284-C1: WebSocket handshake: the request of a rejected handshake was never released (direct memory leak, no credentials needed)

- Symptom: the direct memory of the JVM grows with every request that is not accepted at a WebSocket URI (`<WebSocket name>/...`), until `OutOfMemoryError: Cannot reserve ... bytes of direct memory`.
  The JVM stays up (`-XX:+ExitOnOutOfMemoryError` does not fire for it) but can not serve any request. 1000 requests with a 60 KB body pinned 60 MB, and the body of a request may be as large as
  `nio.server.HttpObjectAggregator.maxContentLength` (`65536`).
- Cause: `WebSocketAuthHandlerOtt` (behind the `HttpObjectAggregator`) did not release the aggregated `FullHttpRequest` when the token was not valid (`401`), when there was no handler for the WebSocket
  (`501`), or when the pipeline could not be set up (an exception). Only an accepted handshake was released (by the handshake of Netty). No credentials are needed to get there: any request whose URI
  starts with `<WebSocket name>/` reaches the handler, with any method and a body.
- Fix: every path of the handler releases the request exactly once: a rejected handshake (new overridable `reject(ctx, request, status)`, it does not throw, so a request is never released twice),
  a failed set-up, a client that is gone while its token is verified, and an event loop that is shut down. An accepted handshake is handed to Netty, as before.
- Behavior change: a request at a WebSocket URI that is not a `GET` without a body is answered `400` before the cache is asked for the token (a valid token is not used up by it any more), an empty
  token (`/ws/chat/`) is `401` without asking the cache, and every rejection carries `Connection: close` (the connection was closed after it anyway).
- Test: `WebSocketAuthHandlerOttTest`. To find a leak of this kind in a test environment run with `-Dio.netty.leakDetection.level=paranoid` (the default samples 1 buffer out of 128). The tests of the project
  (`maven-surefire-plugin` and `maven-failsafe-plugin` of the root `pom.xml`) run with it now (they used `-Dio.netty.leakDetectionLevel=SIMPLE`); `deploy/scripts/run.sh` keeps `SIMPLE`: `paranoid` tracks
  every buffer, it is not for production.

### 🐛 REF284-C4: WebSocket handshake: the one-time token was verified on the Netty event loop

- Symptom: while the token cache is slow or down, every connection of the same event loop stops (HTTP requests, other handshakes, WebSocket frames, health checks, nothing is written back), and no
  credentials are needed to cause it: a handshake with any invalid token is enough.
- Cause: `WebSocketAuthHandlerOtt.channelRead` called `Authenticator.oneTimeTokenVerifyAndDestroy` on the event loop. With the Redis cache (`BootCacheRedisImpl`) that is a network call (`GETDEL`),
  and when Redis does not answer it retries 6 times and sleeps 500 ms between the retries, so the event loop was blocked for seconds per handshake. The default `AuthTokenCacheLocalImpl` does not
  block, but a custom `Authenticator` may.
- Fix: the token is verified by the business executor (`NioConfig.cfg.getBizExecutor()`, the one that runs the controllers), and the handshake continues on the event loop of the channel. An
  executor that rejects the task (the queue is full, or it is shut down) is answered `429` like a rejected HTTP request, a token that can not be verified (the `Authenticator` throws) `503`, and an
  invalid token `401` as before. New constructor `WebSocketAuthHandlerOtt(Injector, Set<String>, Executor)` to use another executor, the existing constructor uses the business executor.
- API: `Authenticator.oneTimeTokenVerifyAndDestroy` is called on a business thread, never on an event loop, so an implementation may block (it must be thread-safe, as before). The Javadoc says so.
- Behavior change: what a client sends before it has the answer of its handshake is dropped (RFC 6455 4.1 does not allow it). The retries of `BootCacheRedisImpl` were still there (6 times with 500 ms, now on a
  business thread): see the follow-up below.
- Follow-up (a review of the fix found the retries still there): the check of the token does not wait for Redis any more. `BootCacheRedisImpl.oneTimeTokenVerifyAndDestroy` makes one call, with no retry and
  no sleep (a retry of `GETDEL` is not safe either: the first call may have consumed the token and lost its answer). A Redis that does not answer is an error, not an unknown token: the call throws
  (`JedisException`, or `IllegalStateException` when there is no master) and the handshake is answered `503` (it was `401` after 3 s when there was no master). A call that needs a connection of the pool
  waits for it at most `redis.Pool.MaxWait.Millis` (new key of the Redis cfg file, default `2000`, negative = for ever, `0` = does not wait): the pool of Jedis waits for ever by default (measured: Jedis 8.1.0,
  `maxWait` -1 ms, 8 connections), so when every call took the 2 seconds of the socket timeout the business threads piled up behind the 8 connections. `oneTimeTokenPut` (called by the application
  after its own login) keeps the retries. An `AuthTokenCache` of the application: `oneTimeTokenVerifyAndDestroy` returns `null` for a token that is not valid, and throws when the cache can not be reached (see its Javadoc).
- Test: `WebSocketAuthHandlerOttTest.theTokenIsNotVerifiedOnTheEventLoop` (one event loop, a verification that waits: another connection is still served), `BootCacheRedisImplOneTimeTokenTest` (8: a Redis that
  does not answer or answers an error, and a missing master, fail in less than 400 ms instead of 3 s with one call; a pool of one connection that is in use fails after the configured wait, against a real socket).

### 🐛 REF284-C2: the business executor of the default `VirtualThread` mode had no limit and kept an idle thread for every request

- Symptom: with a generated cfg file (`nio.server.BizExecutor.CoreSize=0` and `MaxSize=0` are active lines) the requests that are processed at the same time were not limited, and every request left an idle
  thread behind for 60 seconds: 5 000 requests per second held about 300 000 of them (about 0.5 GB), a slow downstream (a database, the 300 ms of a failed login) piled requests up without limit, and the
  `429` of REF283-V5-08 was never reached. Measured: 800 000 tasks left `poolSize=800000` and 0.9 to 2 GB of heap, the third run had not ended after 3 minutes with `-Xmx2g` (GC).
- Cause: `BootConfig.buildThreadPoolExecutor` made the core size `Integer.MAX_VALUE` (with `allowCoreThreadTimeOut`) for `CoreSize=0`. `ThreadPoolExecutor` starts a new worker for every task while it has
  fewer workers than the core size and never reuses an idle one, so every request kept its worker for the keep alive time, and `MaxSize` and `QueueSize` were never used.
- Fix: the `VirtualThread` mode with a `CoreSize` below 1 (the default) is a pool of a virtual thread per task: no core threads, a `SynchronousQueue` (no waiting list), a keep alive time of 0 (a worker ends
  with its task), and `MaxSize` is the most tasks that run at the same time (`0` = `BootConfig.DEFAULT_VIRTUAL_THREAD_MAX_SIZE`, `10000`). (REF284-4 replaced this pool with a `Semaphore` and a virtual thread per
  task, `BoundedVirtualThreadExecutor`: the limit, the `429` and the numbers below are the same, a pool of virtual threads is gone.) A task above the limit is rejected at once
  (`RejectedExecutionException`: `429` for an HTTP request). Measured: 800 000 tasks in 1.0 to 1.2 s (0.66 to 0.78 million per second, the old pool 0.33 to 0.52),
  `poolSize=0` afterwards, 50 to 300 MB of heap. The gRPC server uses the same pool: a call above the limit is reset at once, the client gets the status `INTERNAL` (`RST_STREAM closed stream. HTTP/2 error
  code: INTERNAL_ERROR`, 19 ms in the test), the other calls of the connection are not affected, and grpc-java logs a `WARNING` with a stack trace for every rejected call (it is not the logging of this
  framework, it can not be rate limited here). A client that retries only on `UNAVAILABLE` or `RESOURCE_EXHAUSTED` does not retry it; a concurrency-limit `ServerInterceptor` that answers
  `RESOURCE_EXHAUSTED` would be the better answer, it is not part of this change.
- Not changed by this entry (REF284-4 later changed the ones that are `VirtualThread` executors): a `CoreSize` above 0 (the classic pool with core threads and a waiting list), `CPU`, `IO` and `Mixed`, a cfg file without the two keys (processors x 2 + 1 and a waiting list of `1000`), the pools of
  Redis, BackOffice and the HttpClient callbacks. `BootConfig.buildThreadPoolExecutor` replaces the pool when the kind of its waiting list changes on a reload, and `allowCoreThreadTimeOut` is set after the
  keep alive time (a keep alive time of 0 is only allowed while the core threads do not time out).
- `AbortPolicyWithReport` builds the message of a rejection without `getActiveCount()`, `getTaskCount()` and `getCompletedTaskCount()` (they visit every worker under the lock of the pool: with 10 000 workers
  every `429` of a flood would pay for that), and the full report is logged once per second with the number of the rejections that it holds back; the log of the `429` of `NioServerHttpRequestHandler` is
  limited the same way (new `LogRateLimiter`).
- `gRpc.server.BizExecutor.QueueSize` is `1000` by default (it was `Integer.MAX_VALUE`, the same as REF283-V5-08 for `nio.server.BizExecutor.QueueSize`; it is only used by `CPU`, `IO`, `Mixed` and a `CoreSize` above 0).
  A warning is logged at the start when `MaxSize` (VirtualThread) or `QueueSize` (the other modes) is unlimited.
- Upgrade: an application that really has more than 10 000 requests in processing at the same time (long polling, very slow downstream calls) raises `nio.server.BizExecutor.MaxSize` and
  `gRpc.server.BizExecutor.MaxSize` (`2147483647` is unlimited again, without the idle threads) and watches its memory; every other application only sees `429` under an overload, where the pile-up was unlimited.
- Test: `BootConfigThreadPoolTest` (6 of 9 fail on the old pool), `NioConfigLimitsTest`, `LogRateLimiterTest`, and `NioServerHttpRequestHandlerLimitsTest` (the real `NioServerHttpRequestHandler` and
  `HttpNioChannelInitializer` pipeline over real sockets: with a limit of 2, two requests are processed and the next two get `429` while those are still running, and the limit is free again afterwards;
  it fails on the old `BootConfig`).

### 🐛 REF284-C3: no back pressure on the write side: a client that reads slowly (slow read) kept its response in the memory of the server

- Symptom: a client that asks for a large response and takes a few KB every few seconds keeps the response (a `byte[]` of its whole size) and its connection in the memory of the server as long as it wants.
  `HttpIdleStateHandler` watches the progress of the flush (REF283-V5-08) and any progress resets it. Measured: a response of 30 MB read at about 2 KB/s: the connection was still open after 20 seconds (the idle
  time of that test: 5, the default is 60). N such connections hold N times the response (`OutOfMemoryError`), and with the unlimited business pool (REF284-C2) a public URL is enough, no credentials are
  needed. Nothing in the server read `Channel.isWritable()`, and no water mark was configured (the 32 KB / 64 KB of Netty were in effect).
- Fix: (a) new `ResponseWriteTimeoutHandler`, the first handler of the HTTP pipeline (behind the SSL handler, in front of the HTTP codec and the WebSocket frame encoder, so it sees the bytes that go to the socket).
  While the client has not taken what the server wrote (a busy period), it has `nio.server.ResponseWriteTimeoutSeconds` (default `30`, `0` = no limit) first, once, then it has to take
  `nio.server.ResponseWriteMinBytesPerSecond` (default `10240`) bytes for every second: what the busy period wrote up to and including a write has to be taken by `start + 30 s + bytes / 10240`, otherwise the
  connection is closed. A client that reads at least that fast is never cut, however large the response is, one that reads slower is closed as soon as it is behind that line, one that reads nothing after
  the 30 seconds. To see the progress while a write is going on, a large write (a `ByteBuf` above 8 to 64 KB, 2 seconds of the minimum speed) is written as pieces, in order: the promise of a piece is done when
  the client (for TLS, the TLS records of it) has taken it, the promise of the write is the one of the last piece. `ResponseWriteMinBytesPerSecond=0`: no minimum speed, no pieces: every write has `30` s from the
  moment that it is the next one that the client reads. It also covers the frames that a WebSocket handler writes, and costs nothing for the usual response: the one timer of the connection is only scheduled
  for a write that is not taken when the flush returns. (b) `nio.server.socket.WRITE_BUFFER_LOW_WATER_MARK` and
  `WRITE_BUFFER_HIGH_WATER_MARK` (`32768` and `131072`, must be positive, low not above high) are applied to the connections. (c) The next request of a connection is not processed before the response of the
  previous one is written to the socket (REF284-M3): a client that does not read has one response in the memory of the server, not one for every request that it sends.
- The first version of the handler gave a write `30 s + size / 10 KB per second` from the start of the write: the time did not depend on what the client read, so a client that read 2 KB/s of a response of 16 MB was
  not cut for 28 minutes (30 MB: 52 minutes), the same as one that read nothing. Measured on a real connection with the audit's case (16 MB, a client that reads 2 KB/s, the defaults): not closed at 45 seconds, and
  closed at 52 seconds with the line above (the kernel had taken 184 KB by then, that is 18 seconds of the minimum speed).
- Behavior change: a client that reads slower than 10 KB/s is closed when it is behind the line (the grace period of 30 seconds is given once for a busy period, not for every write); lower
  `nio.server.ResponseWriteMinBytesPerSecond` (e.g. `1024`) or raise `nio.server.ResponseWriteTimeoutSeconds` for such clients. The handler is no longer between the HTTP codec and the chunked handler.
- A handler that pushes messages (WebSocket) has to check `Channel.isWritable()` before it writes, a message that is written to a client that does not read stays in the memory until the connection is closed
  (documented at the keys and in GUIDE 9.5). `NioHttpUtil.sendText` still turns a response into one `byte[]`: a large content should be sent with `sendFile` / `sendData`, which stream it.
- Test: `ResponseWriteTimeoutHandlerTest` (20: the speed line with a clock that the test moves, the pieces are the same bytes in the same order and their promise is done with the last one, a client at the
  minimum speed is never cut over 1000 seconds, one at a fifth of it is closed at the 4th piece, the grace period is given once for a busy period; also on a real connection: a client that reads 20 KB/s of a
  24 MB response is closed, one that reads fast gets every byte in order), `ResponseWriteTimeoutTlsTest` (the real `NioServer` over TLS: the same two cases through the TLS records),
  `NioServerHttpRequestHandlerLimitsTest` (the real response path, `NioHttpUtil.sendResponse`, over real sockets: a 16 MB response is cut when the client stops reading and is delivered to a client that
  reads; without the handler the connection stays open), `HttpNioChannelInitializerPipeliningTest` (where the handler is in the pipeline), `NioConfigLimitsTest`.
- Cost: none that can be measured: 8 keep-alive clients against the real handler stack (4 event loops) on the loopback made 103 000 requests per second with the new handlers and 102 000 without them
  (4 rounds each, the rounds differ by up to 10 % among themselves; measured with the first version of the handler). With the handler below the HTTP codec (a response is two writes, only a write above 8 to
  64 KB is cut into pieces) a micro benchmark (`EmbeddedChannel`, a response of 200 bytes) shows 20 to 66 ns more for a response, the codec itself takes 490 to 710 ns; the throughput was not measured again.

### 🐛 REF284-M2: connections: the TLS handshake ran on the event loop, its timeout was never applied, no limit of the connections, the address filter came after the handshake

- Symptom: (1) the TLS handshake of every connection was computed on the event loop (`SslHandler` was created without an executor for its delegated tasks): the private key signature costs 0.7 ms
  (RSA-2048) to 4.4 ms (RSA-4096), so a flood of handshakes kept every event loop busy and stopped the connections that were open (HTTP, WebSocket). Measured: the key manager of the server was called on
  `Netty-HTTP.Worker-4-pt-1`. (2) `nio.server.ssl.HandshakeTimeoutSeconds` (documented `30`) was read and printed at the start, but never applied: the 10 seconds of Netty were in effect. (3) The connections
  were not limited: a client that opens connections and sends nothing used up the file descriptors and the memory of the server. (4) `nio.server.filter.CallerAddress.*` was checked on the business
  executor, after the TLS handshake, the decoding and the dispatch of the request: a blocked address still cost all of them.
- Fix: new first handler of every connection, `ConnectionGuardHandler` (before the TLS handler), closes at once a connection above `nio.server.MaxConnections` (default `10000`, all the bindings together,
  `0` = unlimited, a warning is logged) or above `nio.server.MaxConnectionsPerAddress` (default `0` = unlimited, an IPv6 client counts by its /64 network), and a connection from an address that
  `nio.server.filter.CallerAddress.*` blocks. The filter is applied here for the address options that need no DNS lookup (`String`, `HostString`, `AddressString`, `HostAddress`); with `HostName`,
  `AddrHostName` and `CanonicalHostName` it is applied to the request as before (a reverse lookup on the event loop would stop it). The limits and the filter are read for every connection, a reload applies
  to the next one. A refused connection never reaches the other handlers (they are removed first, so that their counters, `NioCounter.ActiveChannel`, do not see a connection that they were not told about),
  the guard leaves the pipeline of the connections that it accepts, the log of the refused ones is one line per second. The TLS handshakes are computed by their own daemon threads
  (`nio.server.ssl.HandshakeExecutor.Size`, `0` = half of the processors, at least 1; `NioChannelInitializer.shutdown()` stops them, `NioServer.shutdown()` calls it), and
  `nio.server.ssl.HandshakeTimeoutSeconds` is applied (`SslHandler.setHandshakeTimeoutMillis`, `0` = no limit, a warning is logged).
- Behavior changes: (a) a default limit of `10000` connections, a server that keeps more open (WebSocket) raises `nio.server.MaxConnections` (and the open file limit, `ulimit -n`); (b)
  `nio.server.ssl.HandshakeTimeoutSeconds` has the default `10`, which is what was in effect (the documented `30` was not): a cfg file that sets a value gets it now; (c) `MaxConnectionsPerAddress` is off
  because behind a load balancer, a reverse proxy or a NAT every client has the same address: set it when clients connect directly; (d) a blocked address is closed instead of answered with `403` (for the
  address options that need no DNS lookup).
- Not part of this change: a rate limit of the new connections or the requests of an address.
- Test: `ConnectionGuardHandlerTest`, `NioServerConnectionDefenseTest` (the real `NioServer`: the private key is used on the handshake threads, 3 of 3 fail on the old initializer; the handshake timeout of the
  cfg file closes a client that does not start the handshake; the third connection of a limit of 2 is closed, and its place is free again after another one closes), `NioConfigLimitsTest`.

### 🐛 REF284-M3: HTTP/1.1 pipelining: the responses were not in the order of the requests, and a connection could have many requests running

- Symptom: two requests in one write, `GET /slow` (800 ms) and `GET /fast`: the first response on the wire was the one of `/fast`, a client takes it as the response of `/slow` (RFC 7230 6.3.2: the responses
  are in the order of the requests; `HttpServerCodec` also keeps the methods of the requests for its HEAD / 204 / 304 decisions, a response out of order shifts them). A connection could also have many of
  its requests in the business executor at the same time: all the pipelined requests that the codec decodes, up to its `maxPipelineDepth` of 128 unanswered requests (the 129th makes the decoder throw
  `IllegalStateException`): 128 of 2 000 pipelined requests were processed at once in the test, 128 virtual threads for one connection, more than a million for 10 000 connections (REF284-C2, REF284-M2).
- Cause: the business handler answers from the business executor, every request on its own thread, the response of the first request that finishes is written first.
- Fix: new `HttpPipeliningHandler` (right after the `HttpObjectAggregator`, before ping, the WebSocket handshake and the business handler). A request is handed over only when nothing is in progress on the
  connection: the last content of the previous response is written to the socket (the client has taken it, REF284-C3). A request that arrives before that waits, at most
  `nio.server.HttpPipeliningMaxQueued` (default `16`, `0` = no pipelining) of them: a client that sends more is closed (it has to retry what was not answered, RFC 7230 6.3.2). While requests wait the
  connection stops reading (`autoRead` is false, TCP slows the client down) and reads again when they are handed over, so a connection holds at most what one read of its socket returned (up to 64 KB); a client
  that does not pipeline never waits and the reading is never touched. A request that is not keep-alive (`Connection: close`, HTTP/1.0) is the last one that is served, what comes after it is dropped
  (RFC 7230 6.6). A `101` response (WebSocket) ends the HTTP of the connection. What waits is released when the connection closes.
- Not covered by `HttpPipeliningHandler`: the handlers before the aggregator (the multipart file upload handlers) answer on their own, they are not serialized with the others. Follow-up (a review found that an upload
  pipelined behind `GET /slow` was answered first, the same disorder as the one above): new `PipelinedUploadGuard` (behind the codec, in front of the upload handlers, only when the application has upload
  handlers). It counts the requests that are not answered (a request is answered by its last content, a `FullHttpResponse` is one, `1xx` is not). A multipart request that arrives while the count is not 0 (also
  one whose `Content-Type` can not be understood) is refused: it is dropped with the rest of what the client sends, the responses that are owed are written, and the connection is closed a second later (the client
  is still sending the body, closing at once may reset the connection before it has read them). A client that sends the upload after the response (a browser, curl) is never refused, a request that is not an upload
  is never touched, an upload behind an upload that is not answered is refused too. A client that pipelines an upload has to retry it (RFC 7230 6.3.2).
- Test: `HttpPipeliningHandlerTest`, `HttpNioChannelInitializerPipeliningTest` (real sockets, 2 of its 3 socket tests fail without the handler: the PoC of the audit, `/slow` and `/fast`, is answered in
  the order of the requests; a client that does not pipeline is not slowed down and is read again after a pipelined burst; a flood of 2 000 pipelined requests is closed after the first one is processed),
  `NioServerHttpRequestHandlerLimitsTest` (the same PoC against the real `NioServerHttpRequestHandler`: answered in order with the handler, out of order without it; 100 keep-alive requests, each sent the moment
  that the previous response arrives, are all served without waiting), `HttpNioChannelInitializerWebSocketTest` (the WebSocket handshake and its frames through the whole pipeline), `PipelinedUploadGuardTest` (15)
  and `HttpNioChannelInitializerHandlerExecutorTest` (real pipeline and sockets: the upload behind `GET /slow` is refused and the connection closed after the response of `/slow`, without the guard its response comes first;
  an upload on a keep-alive connection after a response is served, and so is the next one).

### 🐛 REF284-M1: the file upload handlers and the business handlers of the application ran on the event loop (the comment said they did not)

- Symptom: `HttpNioChannelInitializer` added the handlers that an application registers (`@Service(type = FileUpload)` and `type = Business`) without an executor group, under a comment that said they run "in a
  different thread than an I/O thread". They ran on the event loop: the disk (every chunk of an upload), `authenticate()` (Redis, LDAP) and `onFileUploaded()` (a database, a virus scan) of the application stopped
  every connection of that event loop for as long as they took. Measured (one event loop, `onFileUploaded` waiting): another connection's `GET` was not answered until it returned.
- Fix: those handlers run on `nio.server.HandlerExecutor.Size` (default `64`, `0` = the event loop as before) single-thread executors (virtual threads when `nio.server.BizExecutor.mode=VirtualThread`, otherwise
  daemon threads). A connection gets one of them for all its handlers, in order. The handler of the framework (`Biz_jExpress`, it hands every request over to the business executor), the ping handler and the
  heartbeat handlers stay on the event loop. New `ExecutorBackpressureHandler` (before the first upload handler): the chunks of an upload would pile up in the unbounded queue of an executor that is far behind
  (the event loop used to stop reading by itself while the handler waited), so a connection whose executor has more than 128 tasks waiting is not read until it is down to 32 (`autoRead`; it does not start a read
  that another handler stopped). `NioChannelInitializer.shutdown()` stops the executors. `BootHttpFileUploadHandler` marks the request as in progress while `onFileUploaded` runs (`HttpIdleStateHandler`).
- Behavior change: `authenticate`, `isValidRequestPath`, `getCallerFileUploadSizeLimit_Bytes` and `onFileUploaded` of an upload handler, and the handlers of `type = Business`, are called by a thread of the handler
  executor, not by the event loop. They may block, and a call that takes long delays the connections that share its executor (hence 64 of them). `onFileUploaded` always got a temp file that is deleted when it
  returns (REF283-V6-05): move or copy it inside the method, the Javadoc says so now. Set `nio.server.HandlerExecutor.Size=0` to have the old behavior.
- Not changed: the handlers that `WebSocketPipelinesInitializer` and the WebSocket business handlers add (they run on the event loop, a handler that blocks must use its own executor), the ping handlers.
- Test: `HttpNioChannelInitializerHandlerExecutorTest` (the real pipeline over real sockets with one event loop: with the executor another connection is served while `onFileUploaded` waits, with
  `HandlerExecutor.Size=0` it is not: the finding; a 3 MB upload arrives in order; the threads that run the application's methods), `ExecutorBackpressureHandlerTest`.

### 🐛 REF284-M4: macOS and BSD: the server did not start (the kqueue transport created the event loops of epoll)

- Symptom: the kqueue branch of `NioServer` called `EpollIoHandler.newFactory()` (and the default `nio.server.multiplexer=AVAILABLE` takes that branch on every host that has kqueue): macOS and BSD failed at the
  start with `UnsatisfiedLinkError: failed to load the required native library`. A Linux developer does not see it. Checked on a host without epoll: the failure is in the classes of `io.netty.channel.epoll`.
- Fix: `KQueueIoHandler.newFactory()`. The choice (`selectMultiplexer`), the event loops (`newIoHandlerFactory`) and the server channel (`serverChannelClass`) of a transport are three small methods of
  `NioServer`, so that they can be tested on any host. Nothing changes for epoll and the JDK selector.
- Test: `NioServerTransportTest` (the choice for every combination of the setting and of what the host has, the server channel, and on a host without kqueue the failure of the kqueue factory is in the classes of
  kqueue, not of epoll), `NioServerTransportSmokeTest` (the real `NioServer` is started on every transport that the host can load, the JDK selector on every host, epoll on Linux, kqueue on macOS and BSD, and answers
  two requests on one connection over a real socket; with the JDK factory replaced by the epoll one the test fails with `UnsatisfiedLinkError: failed to load the required native library`, the failure that macOS had).
  It was run on a Windows host, where only the JDK selector is available: the kqueue case has not been run, it runs on a macOS or BSD host (`jexpress-core` depends on the `osx-x86_64` and `osx-aarch_64` native libraries
  of `netty-transport-native-kqueue`, see REF284-minor8).

### 🐛 REF284-M5: the HTTP server had no graceful shutdown: when the JVM was asked to stop, the requests in progress were reset

- Symptom: nothing called `NioServer.shutdown()` when the JVM stopped (SIGTERM, a rolling deployment): the hooks that existed (the business executor, the health monitor, the idle monitors, the logging, each on its
  own, all at the same time) did not stop the listener, did not wait for the requests that were in progress and shut the business executor down under them. Measured with a request that takes 5 seconds and a JVM
  that is asked to stop while it runs: the client was reset after 0.4 s (the gRPC server has a hook that waits 5 s).
- Fix: `NioServer.bind` registers the hook `ShutdownHook.NioServer`, which runs `NioServer.shutdown()` (an application can call it, or `shutdown(delayMillis, timeoutMillis)`): (1) the server is shutting down
  (`HealthMonitor.isShuttingDown()`): the ping answers `503` (a load balancer takes the instance out, whatever `nio.server.ping.sync.PauseStatus` says) and the answers end their connections
  (`Connection: close`); (2) it keeps serving for `nio.server.Shutdown.DelaySeconds` (default `0`; set it to a little more than the health check interval of the load balancer, e.g. `5`); (3) it stops
  listening; (4) a connection that has no request in progress (received, processed or answered: `HttpRequestReadTimeoutHandler.isReceiving`, `HttpIdleStateHandler.hasRequestInProgress`) is closed after what it
  still has to write, the others when their request is answered, a WebSocket is told `1001`, for at most `nio.server.Shutdown.TimeoutSeconds` (default `30`, `0` = no waiting); (5) the connections that are
  still open are closed, then the TLS threads, the handler executor, the event loops and, when the JVM is exiting, the business executor. The hook of `NioConfig` (it runs at the same time) does not shut the business
  executor down while the server runs (`NioConfig.setBizExecutorOwnedByServer`), an application that stops the server and starts it again keeps its business executor (it is shut down when the JVM exits).
  The JVM does not exit before the server is stopped, at most `Shutdown.TimeoutSeconds` plus a few seconds.
  **REF284-R3M1 changed this**: the keys are `shutdown.DelaySeconds` and `shutdown.TimeoutSeconds` of `boot.conf` (for all the servers), and the hook is the `DRAIN` phase of the one hook of the process, after
  which the configurations, the clients and Log4j are closed.
- Behavior change: `NioServer.shutdown()` waits for the requests in progress (at most `nio.server.Shutdown.TimeoutSeconds`); the answers during the shutdown end their connection. The log entries of the requests that
  finish during the shutdown may be lost: Log4j2 stops its logging system with its own hook at the same time (the framework does not change that; REF284-R3M1 does: Log4j stops last).
- Test: `NioServerGracefulShutdownTest` (the real `NioServer`, pipeline and handler over real sockets: an idle connection is closed at once and the server stops listening; a request in progress is answered in
  full and its connection closed after it, while the server waits for it; a request that does not end is cut at the time of the configuration; the delay; the hook; the business executor is not taken away
  before; a server that was never started), `ConnectionDrainTest`.

### 🐛 REF284-M6: WebSocket: fragmented messages were dropped, a dead peer was never noticed, no limit of the connections of a caller

- Symptom: (1) a message that a peer or a proxy sends in fragments (RFC 6455 5.4: a Text or Binary frame without FIN, then Continuation frames) lost its Continuation frames
  (`WebSocketFrameToByteBufDecoder` took only Text and Binary), so the STOMP frame was never complete: the application never saw it, and the next message was joined to the stump of it (`/queue/aSEND`).
  (2) `HttpIdleStateHandler` and `HttpRequestReadTimeoutHandler` leave a WebSocket alone and the server never pinged it: a peer that was gone without a close (a phone that left the network, a NAT that dropped
  the entry) kept its connection until the TCP keep-alive of the kernel found out (2 hours by default). (3) Nothing limited the WebSocket connections of one caller: a logged-in user can get one-time tokens and
  open connections until the server runs out of file descriptors. (4) A WebSocket stayed open after its caller logged out or the token was revoked.
- Fix: (1) `WebSocketFrameToByteBufDecoder` passes the payload of Continuation frames to the STOMP decoder (a stream decoder, it takes the payloads in order). A WebSocket whose handler takes `WebSocketFrame`
  (not STOMP) gets a `WebSocketFrameAggregator` (`ws-aggregator`, between the protocol handler and the handler): the handler gets one frame for a message, and the size of a message is limited by
  `nio.server.WebSocket.maxFrameSize` like the size of a frame (a handler that collected the fragments itself had no limit); the control frames (Ping, Pong, Close) pass. (2) new `WebSocketIdleHandler`, added before the protocol
  handler of every accepted WebSocket: a Ping when nothing was written for half of `nio.server.WebSocket.IdleTimeoutSeconds` (default `120`, `0` = never), a connection that has read nothing (not even the Pong,
  which every WebSocket peer sends by itself) for that time is closed with `1001`. (3) `nio.server.WebSocket.MaxConnectionsPerUser` (default `20`, `0` = unlimited): a handshake above it is answered `429` (its
  one-time token is used up); the identity is issuer, tenant, id and uid (`WebSocketConnectionLimiter`), a caller that has none is not counted; the place is given back when the connection closes, whatever the
  reason. (4) `nio.server.WebSocket.MaxLifetimeSeconds` (default `0` = no limit): the connection is closed with `1001` when it is that old, the client connects again with a new one-time token, so the
  application authenticates the caller again.
- Behavior change: a WebSocket peer that does not answer a Ping (RFC 6455 5.5.2 requires it) is closed after `120` seconds of silence; a caller has at most `20` WebSocket connections; a handler of
  `WebSocketFrame` no longer gets `ContinuationWebSocketFrame`s: the fragments of a message arrive as one `TextWebSocketFrame` or `BinaryWebSocketFrame` (a message above the maximum size raises a
  `TooLongFrameException` to the handler).
- Not covered: a rate limit of the one-time tokens (`Authenticator.oneTimeTokenAuthenticate` is the application's), a check of the token of the caller during the life of a connection other than
  `MaxLifetimeSeconds`.
- Test: `WebSocketFrameToByteBufDecoderTest` (a message in several fragments, binary too, several messages in order; 3 of 5 fail on the old decoder), `WebSocketIdleHandlerTest`,
  `WebSocketConnectionLimiterTest`, `WebSocketAuthHandlerOttTest` (the limit per caller, a place that is given back, the position of the idle handler; a message in 3 fragments is one frame, a Ping between the
  fragments is answered and not delivered, a message above the maximum size is refused: the 3 fail without the aggregator).

### 🐛 REF284-M7: exceptions of a connection: one log entry with the whole stack trace for every one, the connection stayed open, a failed request was answered keep-alive

- Symptom: (1) `POST` with `Content-Type: multipart/form-data; boundary=` (no value; also `boundary="`) threw `StringIndexOutOfBoundsException` in `MultipartUtil` (`StringUtils.substringAfter` returns `""`, not
  null like the `StringUtil` of Netty that the code was copied from) in the first handler that looks at a request (`BootHttpFileUploadRejector`, `BootHttpFileUploadHandler`), without credentials: the request got no
  answer, a log entry with a stack trace was written, and the connection waited for the idle timeout. (2) After a decoding failure (`Bad Header Line`) Netty's decoder discards the rest of the stream, but the
  answer `400` was `keep-alive` (`HttpUtil.isKeepAlive` of the failed request is true): the client sent the next request on a connection that never answered. (3) `NioHttpUtil.onExceptionCaught`, the
  `exceptionCaught` of every handler of the framework, logged every exception of every connection with its whole stack trace (a few KB for every garbage connection) and left the connection open, and it ran the
  caller address filter first, with `HostName`/`CanonicalHostName` a reverse DNS lookup on the event loop. (4) An exception of the application in `authenticate`, `isValidRequestPath` or `onFileUploaded` was an
  unhandled exception too: no answer.
- Fix: (1) a multipart `Content-Type` whose boundary has no value raises the `ErrorDataDecoderException("Needs a boundary value")` that Netty raises, and the rejector and the upload handler answer `400`
  (`MultipartUtil.isMultipart` documents it). A parameter that is empty (`multipart/form-data; ;`, `; ; ;`, `; ;boundary=abc`) raised a `StringIndexOutOfBoundsException` in `splitHeaderContentType` (copied from
  Netty, whose own `HttpPostRequestDecoder` throws the same exception for it): it raises an `ErrorDataDecoderException` too (the text does not echo the header), so it is `400`; the upload handler also
  answers `400` for any other exception of the decoder of Netty (its constructor, `offer`). Every combination of ` `, `;`, `a` and `=` up to 7 characters after `multipart/form-data` is tested: nothing but an
  `ErrorDataDecoderException` leaves the parser. (2) A request that failed to decode is answered `Connection: close` and the connection is closed. `NioHttpUtil.sendText` says `Connection: close` for every
  answer that ends the connection (it did not, also for a request with `Connection: close`). (3) `onExceptionCaught` always closes the connection (the state of the pipeline is not known after an exception that
  nobody handled): an `IOException` (a reset, a broken pipe, a TLS alert) is a debug message, any other exception is one warning per second (with the number of those that were held back, the text is made safe
  for a log with `SecurityUtil.sanitizeCRLF`) without the stack trace (with it at the debug level or `-debug`), and the address filter is not asked. (4) The upload handler answers `500` when an
  application method throws (the connection goes on after `onFileUploaded`, it is closed after `authenticate`), and `400`/`500` for a decoding failure of the body (see REF284-M8).
  The log of the `429` of a full business executor (the third problem of the audit's M-7) is the one of REF284-C2.
- Behavior change: a connection that raised an exception that no handler handled is closed (it was kept); `Connection: close` is in the answers that end the connection.
- Test: `NioHttpUtilExceptionCaughtTest` (6, they all fail on the old method), `NioServerErrorResponseTest` (the real pipeline: a failed request is answered `400` with `Connection: close` and the
  connection ends, a boundary without a value and an empty parameter are answered `400`; a normal keep-alive connection is not changed), `BootHttpFileUploadHandlerLimitsTest`, `MultipartUtilTest`.

### 🐛 REF284-M8: file upload: the temp folder broke every connection, the decoder exceptions were not answered, the form fields and the number of uploads were not limited

- Symptom: (1) the temp folder was prepared in a static initializer of `BootHttpFileUploadHandler`, and the handler is created for every new connection: when the folder could not be created (a path below a
  file, no permission) the class failed to initialize (`ExceptionInInitializerError`, then `NoClassDefFoundError` for every connection): the server started without a message and closed every connection that it
  accepted, the ones of the other URLs too. (2) `HttpPostRequestDecoder.offer()` throws `ErrorDataDecoderException` for a body that is not valid multipart (a part without `Content-Disposition`, an unknown
  `Content-Transfer-Encoding`, an unknown charset, more than 128 fields) and for a disk error: nobody answered, the client waited. (3) Only the file part was measured: the value of a form field is read into the
  heap by `getValue()` up to the size that the caller may upload, for every request at the same time, and any number of uploads could be in progress (each one a file of up to that size on the disk).
- Fix: (1) the folder is prepared by `BootHttpFileUploadHandler.initTempDirectory` at the start of the server (`NioChannelInitializer.onServerStart`, called by `NioServer.bind` before any thread is
  started): an unusable folder stops the start with `nio.server.webserver.tempupload` and the reason; the constructor of the handler never throws (it logs an error once, the uploads then fail with `500`).
  (2) A `DecoderException` of the decoder is answered `400` (`500` when its cause is an `IOException`: the disk) and the rest of the request is dropped, the temp files are deleted. (3) A form field above
  `nio.server.webserver.upload.MaxAttributeBytes` (default `1048576`, `0` = unlimited) is answered `413` as soon as it is seen (also while it is still arriving), and an upload above
  `nio.server.webserver.upload.MaxConcurrent` (default `100`, `0` = unlimited, a warning is logged) in progress is answered `429`; the place is given back when the request ends or the connection closes.
- Not a problem (the audit was wrong): `DiskFileUpload.deleteOnExitTemporaryFile = true` does not make the JDK keep the path of every temp file. `DefaultHttpDataFactory` creates the files with its own
  `deleteOnExit=false` (measured: 1 000 uploads with 1 000 form fields registered no path, whatever the static says), and for a file that does ask for it the `DeleteFileOnExitHook` of Netty drops the path when the
  file is deleted (control: 1 000 paths while the files existed, 0 after `delete()`). The two lines that set the static were removed (they had no effect). Stale temp files after a crash are not deleted at the
  start: a folder that two instances share would lose the files of the other one.
- Test: `BootHttpFileUploadHandlerLimitsTest` (8; 7 fail on the old handler, the 8th needs the new method: the PoC of the static initializer below), `NioServerErrorResponseTest`. PoC (old code): `new Handler()`
  throws `ExceptionInInitializerError` the first time and `NoClassDefFoundError` the next two; with the fix the handler is created every time and the server refuses to start.

### 🐛 REF284-minor2: a value that Netty rejects started the server and failed every connection

- Symptom: `nio.server.httpServerCodec.MaxInitialLineLength`, `MaxHeaderSize`, `MaxChunkSize` (0 or less) and `nio.server.HttpObjectAggregator.maxContentLength` (less than 0) were not checked. Netty checks them when
  the codec and the aggregator are built, and they are built for every connection (`initChannel`): the server started and listened (`new HttpServerCodec(0, 8192, 5242880)` fails with
  `IllegalArgumentException: maxInitialLineLength : 0 (expected: > 0)`), and closed every connection that it accepted. A socket option that the socket rejects (`SO_BACKLOG` below 0, `SO_RCVBUF` and `SO_SNDBUF` of 0 or
  less) is not an error for Netty, it logs a warning (`Failed to set channel option`) for every connection that it is set on. `nio.server.socket.CONNECT_TIMEOUT_SECONDS` was set as `CONNECT_TIMEOUT_MILLIS` on the
  connections that the server accepts: it is the time of the `connect()` of a client channel, a connection that was accepted is connected, it never had an effect. (The options that ran the event loops on virtual
  threads, and the description of `CoreSize`, are REF284-4 and REF284-C2.)
- Fix: `NioConfig` fails the load of the cfg file, with the names of the keys in the message, for `httpServerCodec.MaxInitialLineLength`, `MaxHeaderSize` and `MaxChunkSize` of 0 or less,
  `HttpObjectAggregator.maxContentLength` below 0 (0 is valid: no request body is accepted), `socket.SO_BACKLOG` below 0, `socket.SO_RCVBUF` and `socket.SO_SNDBUF` of 0 or less, `ssl.SessionTimeoutSeconds` below 0, and
  `EventLoopGroup.AcceptorSize` and `WorkerSize` below 0 (0 = the default, a negative value was taken for it). The keys say it in their descriptions. A binding with a port out of range, or one that is not a number,
  failed the load already, with the key `nio.server.bindings` in the message: it is tested now. `nio.server.socket.CONNECT_TIMEOUT_SECONDS` is removed (the key, `NioConfig.getSoConnectionTimeoutSeconds()` and the
  child option); a cfg file that has the key is read, the key is ignored.
- Test: `NioConfigLimitsTest` (20 new: the defaults and the values of the keys, the 15 values that are rejected, 0 where it is valid, the ports), `ConfigTemplateKeysTest` (the template has no connect timeout of the server).
  The 15 fail without the checks (the load succeeds).

### 🐛 REF284-minor4: downloads: no headers of the server for a `byte[]`, the connection was closed after every download, a `byte[]` download had no end for the HTTP encoder

- Symptom: (1) `NioHttpUtil.sendData` (a `byte[]` download) did not use the headers of the server: no `Strict-Transport-Security`, `Content-Security-Policy`, `X-Content-Type-Options`, no reference and no timestamp
  header, the ones that `sendText` and `sendFile` answer with. (2) `sendData` and `sendFile` closed the connection when the transfer was done, whatever the request said (`Connection: keep-alive` was in the answer
  of `sendFile`): a web page with 20 static files used 20 connections, each with its TLS handshake. `sendData` never wrote the `LastHttpContent` that ends a response: nothing could follow it on the connection (the
  HTTP encoder fails with "unexpected message type" for the next response), and `HttpPipeliningHandler`, which hands the next request over when the last content of a response is written, waited for the end of
  the connection, so a request that was pipelined behind a download was dropped. (3) A transfer that failed (the length that was announced is not reached) was only logged, the connection stayed open.
  (4) `getFileContentType` created a `Tika` for every file (0.69 ms, 0.15 ms with a shared one).
- Fix: `sendData` answers with the headers of the server (first, then its own `Content-Type`, `Content-Length` and `Content-Disposition`). `sendData` and `sendFile` end the response with `LastHttpContent` and close
  the connection only when the request is not keep-alive (`Connection: keep-alive` or `Connection: close` in the answer, as `sendText` says it); a transfer that failed closes the connection. `sendFile` writes the
  `Content-Length` of the file that it sends (the length ends the response now that the connection stays open: it came from the headers of the application before). One `Tika` is shared (it is thread-safe, like the one
  of `FileUtil`).
- Behavior change: the connection of a keep-alive request stays open after a file or a `byte[]` download (it was closed).
- Test: `NioHttpUtilDownloadTest` (9: the real response path in front of the real HTTP codec and `ChunkedWriteHandler`, what the client decodes: the headers of the server, the length and the body of both downloads,
  keep-alive and not, a second response on the same connection, a request that is pipelined behind a download is answered after it, a transfer that fails closes the connection, one detector for the threads). Each
  of the three changes was undone to see the tests fail: no last content (4 fail), no headers or no length (4 fail), no close after a failure (2 fail).

### 🐛 REF284-minor5: `SO_REUSEPORT` was always on (epoll): a second instance on the same port did not fail

- Symptom: `NioServer` set `SO_REUSEPORT` on every epoll server socket. On Linux a second instance that was started on the same address and port did not stop with an address in use error: it listened too, and took its
  share of the new connections, so the old version and the new one served the clients together without a word (and so could any other process of the same user). One bound server socket per address, as the
  server has, gets nothing from it.
- Fix: `nio.server.socket.SO_REUSEPORT`, default `false`; `true` sets the option (epoll only, a warning says that another transport ignores it). Use it when a new version has to start before the old one stops.
- Behavior change: the default is a port that one process can listen on.
- Test: `NioServerTransportTest` (the option is set only when it is configured and the transport is epoll), `NioConfigLimitsTest` and `ConfigTemplateKeysTest` (the key, its default and its place in the template).
  The test of the option itself, on a Linux host, is the connection of a second instance: it has not been run (the build was run on Windows).

### REF284-minor6: the tests of the handlers that had none, and the heartbeat sample that was copied with its mistakes

- Symptom: the tests did not cover `BootHttpFileUploadRejector` (the first handler that a request without credentials reaches), `HeartbeatRecIdleStateHandler` and `HeartbeatSentIdleStateHandler` (the heartbeat of a
  client that is not HTTP). The sample `src/test/java/sample/org/jexpress/nio/server/sample/heartbeat` (people copy a sample): (1) `StringDecoder` without a frame decoder: a message that arrives in two segments is
  two messages, two that arrive in one are one; (2) the count of the idle times (`unRecPingTimes`) was never reset: the 4th idle time of the life of a connection closed it, however many heartbeats came between;
  the events that were not a reader idle event were dropped; (3) the sample could not start, `NioServerSocketChannel` was registered on the event loops of epoll (the mistake of REF284-M4); the client handler wrote
  a `ByteBuf` through the encoder of Strings, used a `SimpleDateFormat` (not thread-safe, with the day twice in its pattern), "released" a `String`, and the console loop sent the second line instead of the one that
  it read, and failed with a `NullPointerException` at the end of the input; (4) `FunnelRateLimiter` (deprecated, in the same folder) was a `HashMap` that all the threads used, and it remembered every key for ever.
- Fix: the sample server and client cut the stream into lines (`LineBasedFrameDecoder` with a limit, `LineEncoder`), the count is reset by whatever the client sends, the other events go on, the transport is the one
  of the channel, and the other mistakes above are gone. The pipelines are `HeartBeatServer.initPipeline` and `HeartBeatClient.initPipeline`, so that they are tested. `FunnelRateLimiter` is thread-safe, remembers at most
  `maxFunnels` keys (10 000; it forgets the funnels that have leaked all the way, and a new key is refused while all of them are in use: it fails closed).
- Not done: a CI that runs the tests (the repository has only CodeQL and dependabot; the tests run with `io.netty.leakDetection.level=paranoid` where somebody runs them, see REF284-C1), `run.sh` stays at
  `SIMPLE` (paranoid follows every buffer: it is for tests).
- Test: `BootHttpFileUploadRejectorTest` (10: an upload is refused, released and the connection is closed, a boundary without a value is answered `400`, what is not an upload is passed on with its reference
  untouched), `HeartbeatIdleStateHandlersTest` (4, with real waits of whole seconds), `HeartBeatSampleTest` (7: pieces, several messages, a line that is too long, the idle times in a row, the events, the
  client), `FunnelRateLimiterTest` (4, with a clock that stands still or moves as the test says; 16 threads on one key). Every change was undone to see the tests fail: 12 failures for the release of the rejector, the
  close of the reader idle handler, the shared heartbeat sequence, the reset of the count, the frame decoder and the `synchronized` of the funnel.

### REF284-minor8: `jexpress-core` depends on the Netty modules that it uses, not on `netty-all`

- Symptom: `jexpress-core` depended on `io.netty:netty-all`, which brings 59 artifacts (24.6 MB) to every application: the QUIC library with its five native libraries (11.6 MB), HTTP/2, HTTP/3, DNS, MQTT, SMTP,
  Redis, Memcache, SOCKS, HAProxy, XML, SCTP, UDT, RxTx, io_uring and their natives. The code uses 26 of them (10.7 MB): transport, buffer, common, `codec-http` (with the WebSocket and multipart classes),
  `codec-stomp`, `handler` (TLS, idle, chunked streams), the epoll and kqueue transports and netty-tcnative. The others are on the classpath for a scanner of dependencies to report, and for nothing else.
- Fix: `jexpress-dependencies` and `jexpress-core` declare `netty-transport`, `netty-handler`, `netty-codec-http`, `netty-codec-stomp`, `netty-transport-native-epoll` and `-kqueue` and netty-tcnative (those bring
  `netty-common`, `netty-buffer`, `netty-resolver`, `netty-codec-base`, `netty-codec-compression` and the unix classes). **The native libraries of epoll and kqueue were not declared: `netty-all` brought them** (the
  dependency without a classifier has the classes only), so they are declared now, as they were resolved (`runtime`): `linux-x86_64`, `linux-aarch_64`, `linux-riscv64` for epoll, `osx-x86_64`, `osx-aarch_64` for
  kqueue. Without them `Epoll.isAvailable()` is false on Linux, and the server runs on the JDK selector without a word (`nio.server.multiplexer=AVAILABLE`). `mvn dependency:tree` before and after: 59 entries, 26;
  the 33 that are gone are `netty-all`, the legacy `netty-codec` and the modules above; nothing is added, the scope of every other entry is the same. An application that uses another Netty module (HTTP/2, DNS ...)
  declares it itself.
- Test: the reactor compiles (main and test of the four modules), and the whole suite runs on the new set. The natives are checked in the resolved tree, not by a test: the host of the build is Windows.
  The HTTP/2 that the REST server does not have (it serves HTTP/1.1; the gRPC server has its own) is a feature, not part of this change.

### 🐛 REF284-logging: an application had no logs (REF284-4 initialized Log4j before the `log4j2.xml` of the application was set)

- Symptom: an application built on the 2.8.4-SNAPSHOT of REF284-4 started and wrote nothing: no log on the console, no `log` folder, and the `log4j2.xml` of the configuration folder was never read (only the errors of
  Log4j's default configuration reached the console).
- Cause: the logging is initialized by `SummerSingularity` after its static initializer has loaded `etc/boot.conf` into `BackOffice` (REF283-17: any Log4j call before that breaks the logging).
  `BackOffice.loadCustomizedConfigs` builds the executor of the BackOffice, since REF284-4 a `BoundedVirtualThreadExecutor`, and its static `Logger` initialized Log4j right there, before
  `log4j.configurationFile` was set. Log4j started with its default configuration and kept it.
- Fix: `BoundedVirtualThreadExecutor` logs through `DeferredLog`, as the other classes that the configs use (REF283-17). The loggers, the messages and the levels of the logging are those of before.
  The rule is in `docs/GUIDE.md` (11).
- Test: `BootLoggingInitTest` runs the start of an application in a JVM of its own (Log4j is initialized once per JVM): the static initializer of `SummerSingularity` loads the boot config, the logging is then
  initialized with a `log4j2.xml`, and the test fails when Log4j was initialized before (its default configuration is in use). The message lists the last classes loaded before `LogManager`, which is the culprit.
  It also checks that the task that the executor rejects is still logged, after the logging is initialized. With the static `Logger` put back the test fails (`configuration=Default@...`, the class is in the list).
  Checked on a complete application (REST, gRPC, MQTT, HTTP client, PDF): the console and the `log` folder have the logs again, with the same log statements at startup as with 2.8.3.

### 🐛 REF284-shutdownNow: `BoundedVirtualThreadExecutor.shutdownNow()` could start a task that waited for a permit

- Symptom: found when the tests of the audit round 3 were run (`BoundedVirtualThreadExecutorTest.shutdownNowDropsTheTasksThatWaitAndEndsTheirThreads` failed once in a full run, and passed alone). In the mode `WAIT`
  (a task waits for a permit in its own virtual thread: the executor of the BackOffice, the callbacks of the HTTP client), `shutdownNow()` is the one of the thread-per-task executor of the JDK: it interrupts the
  threads one after the other. A task that ran ended at its interrupt and gave its permit back, a task that waited and was not interrupted yet got it, and ran after `shutdownNow()`, which drops the tasks that
  wait (its javadoc says so).
- Fix: `shutdownNow()` sets a flag before the interrupts. A task that gets its permit after it gives it back at once and is not started: the next task that waits gets it and does the same.
- Behavior change: none, what `shutdownNow()` was said to do: no task that waits is started after it.
- Not changed: the mode `REJECT` (the business executors of the servers) has no task that waits, a task gets its permit when it is submitted. `shutdown()` lets the tasks that wait run.
- Test: `BoundedVirtualThreadExecutorTest` (+1: the threads are interrupted in the order that lost a task, the thread of the task that holds the permit first, the others when its permit was taken by a task that
  waits: no task runs, and the permit is back).

  | Change undone | Tests that fail |
  |---|---|
  | the flag is not looked at (the 3 tasks that waited ran) | 1 |
  | the flag is set after the interrupts | 1 |
  | a task that is dropped keeps its permit | 1 |

- Tests fixed on the way (races in the tests, found in the same full runs; the code is not changed by them):
  - `BoundedVirtualThreadExecutorTest.isSaturatedTellsWhenARejectingExecutorWouldRejectAndNeverTakesAPermit` waited for `!isSaturated()`, true when the first of the two permits is back, and then checked
    that the two were back. It waits for the two now.
  - `GrpcServerExecutorLimitTest.aCallAboveTheLimitIsRejectedAtOnceAndTheCallsThatRunAreNotTouched` checked that no task ran as soon as the client had its answer: the task that sent it (or the `closed()`
    callback of gRPC) could still run. It waits for the end of the tasks now.
  - Checked with a task that ends 200 ms after the others: the old checks fail each time (`expected [2] but found [1]`, `expected [0] but found [1]`, the failures of the full runs), the new ones pass.

### 🐛 REF284-NC4: gRPC: the report of a call kept the text of every request message until the call ended (a client streaming call used up the memory of the server)

- Symptom: `GrpcServerCallListener.onMessage` added `message.toString()` of every request message to a list that lived until the call ended (the `log4j2.xml` that the framework generates sets the logger to `info`,
  so it was on by default). The text of a protobuf `bytes` field is up to 4 times its size (`\000` for a zero byte): one message of 1 MiB was a text of 4 MiB, one of 4 MiB (the limit of grpc-java) 16 MiB. A client
  streaming or bidirectional call that never half-closes has no end of messages, and the report that is written when the call ends copied the text three more times (`escapeJava`, the join, the report).
  PoC (the listener only, `-Xmx1g`, messages of 1 MiB): 1 message = 5 MiB retained and a report of 5 243 339 characters; 40 messages = 200 MiB retained, and `buildReport` threw `OutOfMemoryError`. The response had the
  same cost: `GrpcServerInterceptor.sendMessage` built `message.toString()` of every response message, at every log level, and kept the last one. The size in the report (`2.client_req.body(N bytes)`) was the
  number of characters of the text: 4 times the size of a `bytes` field.
- Fix: the report of a call keeps at most `gRpc.server.log.maxBodyChars` characters (new key, default `8192`, `0` = no message is logged, they are counted; below `0` fails the load, above `65536` logs a SECURITY WARNING)
  of the request messages, and the same of the response (`BodyLogBudget`). The value is read when the call starts: a reload applies to the next calls.
  - Request: the messages are kept whole, in the order they came (a message that is cut could keep a part of a secret that the masking does not recognize). The first message that does not fit, and every one after
    it, is left out, so the log has no gap, and the report says it: `...(12 messages, 2436 bytes not logged, gRpc.server.log.maxBodyChars=8192)`. A protobuf message that is larger than what is left is not rendered,
    its `getSerializedSize()` is enough to know (the text is not shorter than the size); a message of another type is rendered, and left out when its text is too long. Each message costs one character at least (its
    line break), so a client that streams empty messages fills nothing.
  - Response: the last message, as before (the report of a call with several response messages always showed the last one); a message that does not fit is `(message of N bytes not logged, ...)`, and a call with more
    than one response message adds `(the last of N messages, M bytes in total)`. When the logger of `GrpcServerCallListener` is not at `INFO` no text is built at all (the interceptor built it always).
  - The size in the report is the number of bytes of the protobuf messages on the wire, for all the messages, kept or not (a `CharSequence` or a `byte[]`: its length, another type: the length of its text).
  - `onMessage` calls the budget inside its `try`: a `toString()` that threw (a message of your own type) left the context of the call attached to the thread, now the call goes on.
  Measured again with the same PoC: 1 message of 1 MiB = nothing retained, a report of 521 characters and 1 048 580 bytes; 40 messages: 26 ms (409 ms before) and a report of 525 characters; 2 000 messages (2 GiB on the
  wire): 33 ms and 531 characters.
- Behavior change: a request or response message whose text is above the 8192 characters is not in the report (the report says so). Set `gRpc.server.log.maxBodyChars` for more: the memory that the calls that run can
  take is their number (`gRpc.server.BizExecutor.MaxSize`) x 2 x the value. The bytes in the report are bytes.
- Test: `BodyLogBudgetTest` (18), `GrpcServerBodyLogTest` (15: the listener; the real server with a client streaming call that stays open, 50 messages of 256 KiB: none is kept or rendered while it is open, a stream of
  small messages is logged up to the limit, the last message of a server streaming call, a response of 2 MiB, the limit of the config in the next call), `GrpcServerConfigBodyLogTest` (6: default, template, value,
  negative, reload). Each change was undone to see the tests fail: unlimited budgets (7 fail), no response budget (3), no size check (2), no protection against a `toString()` that throws (2).
  `maxInboundMessageBytes` (`gRpc.server.channel.maxInboundMessageBytes`, default of grpc-java 4 MiB) is the limit of one message, it was there already.

### 🐛 REF284-NM1: a dependency that does not answer (LDAP) kept every login for ever, and when the permits were all kept the whole server answered 429

- Symptom: the permit of a task of `BoundedVirtualThreadExecutor` goes back when the task returns, and nothing limited the time of a task. `LdapAgent` set no timeout on its JNDI connection (the two lines of
  `com.sun.jndi.ldap.connect.timeout` and `read.timeout` were commented out), so a directory server that does not answer (a firewall that drops the packets, a node that hangs, a VIP that is a black hole) kept
  every `POST /login` that waited for it: its virtual thread, its permit of the business executor (default `10000`), its slot in the login throttle, and a platform thread of the JNDI connection (the provider
  reads every connection with a thread of its own). When all the permits were kept, every request (health checks, the other APIs, the calls with a token) was answered `429` while nothing was overloaded, until the
  directory server came back. Any call of an application that has no timeout (JDBC, an HTTP service) did the same.
  PoC (JDK 25.0.5, a directory server over a socket that accepts and does not answer, JNDI on virtual threads): a bind and a search wait for ever (still blocked after 4 s); 500 hung logins held 538 more platform
  threads (2 000 tried: 1 308 hung, 1 346 more threads), so the thread limit of the host or of the container can be reached before the 10 000 permits are; the bind of a connection is bound by the connect timeout, the requests after it by the read
  timeout (1.0 s and 1.5 s in the PoC); the interrupt of a virtual thread that waits for the directory server sets it free in about 10 ms (`InterruptedNamingException`), and JNDI clears the interrupt flag when it throws.
- Fix, in three levels:
  1. The directory server: `ldap.connect.timeout.seconds` (default `5`: the TCP connection and the answer to the bind of the connection) and `ldap.read.timeout.seconds` (default `10`: the answer to a request after it, it is also
     the time limit that a search asks the directory server for), `0` = no limit (a SECURITY WARNING is logged), a negative value fails the load. `LdapAgent.buildCfg` has them as parameters (the old signature stays and uses the
     defaults). The lookup of the user of a login asks for at most 10 entries (`LdapAgent.LOGIN_MATCH_LIMIT`, `SizeLimitExceededException`: a directory with more entries of a login name is not right, the first used to be taken
     silently); the groups of the user, `query` and `queryPerson` of your own code are not limited. A login makes four requests, so it takes 40 s in the worst case with the defaults.
  2. The open connections: `ldap.maxConcurrent` (default `200`, `0` = unlimited, a SECURITY WARNING). `LdapAgent` takes a permit when it connects and gives it back when it is closed (a connection that fails gives it back
     at once, a second `close()` gives nothing), all the agents share them. An agent above the limit fails at once with a `ServiceUnavailableException`, no connection is made: a login is answered `503 Service
     Unavailable` with `Retry-After: 1` (`HttpExceptionHandler`, level WARN, no alert e-mail, the reservation of the login throttle is given back: it is not a failed login). The permits are `ConcurrencyLimiter`.
     A directory server that does not answer costs at most this many logins (and platform threads), whatever the rate of the logins and the number of their addresses.
  3. The time of a task: `nio.server.BizExecutor.TaskTimeoutSeconds` and `gRpc.server.BizExecutor.TaskTimeoutSeconds` (default `120`, `0` = no limit, a SECURITY WARNING is logged, `VirtualThread` mode only), the longest time
     that a task of the executor of the server may run, counted from the moment it starts to run. `BoundedVirtualThreadExecutor.setTaskTimeout` keeps a table of the tasks that run (one entry for each, a `put` and a `remove`),
     one daemon thread looks at it every 250 ms: a task that is over its limit is flagged (`BoundedVirtualThreadExecutor.isCurrentTaskTimedOut()`), counted (`getTimedOutCount()`), logged (one WARN per second, with the stack
     of the thread: it says which call is stuck) and its thread is interrupted, again every second until the task ends (JNDI clears the flag). A reload applies the new limit to the tasks that run under one. There is
     one thread for every task, so an interrupt cannot reach another task. A task that never looks at the interrupt (a loop) keeps its permit.
     The proposal of the audit, a `schedule` and a `cancel` of a `ScheduledFuture` for every task, was not taken: at 100 000 requests per second it is two operations on one locked queue for each, and without
     `setRemoveOnCancelPolicy(true)` a cancelled task stays in the queue for the whole limit (12 million objects at 120 s), the table costs one `put` and one `remove` of a hash map.
     HTTP: a request that ends with an exception after the limit (the exception of the service, or the 5xx that `BootHttpRequestHandler` made of it) is answered `504 Gateway Timeout` with the error `SERVICE_TIMEOUT` (`BootErrorCode`), a
     WARN in the log and no alert e-mail for each of them (`HttpExceptionHandler.nakFatal`): it was `500` `APP_INTERRUPTED` or `ACCESS_ERROR_LDAP`, FATAL, with an e-mail to the developers. A request that ends with a normal answer
     keeps it. `NioServerHttpRequestHandler.onServiceTimeout` is the place to answer in another way. gRPC: the call is closed with `DEADLINE_EXCEEDED` (the exception of the service, or the status that the service chose for the
     interrupt), it was `UNKNOWN` with a SEVERE log of gRPC. The task of gRPC is what the executor runs for a call: the callbacks of a call are run one after the other, and the ones that wait are run by the same task, so a
     stream whose messages always wait is one long task.
- Behavior change: a request, or a call, that takes longer than 120 s is interrupted and answered `504` (`DEADLINE_EXCEEDED`), set `nio.server.BizExecutor.TaskTimeoutSeconds` (`gRpc.server.BizExecutor.TaskTimeoutSeconds`) for the
  service that has to take longer; an LDAP request that does not answer within 5 or 10 s fails (`502` with the alert of an IO failure, as a refused connection did); at most 200 LDAP connections are open at the same time.
- Test: `BoundedVirtualThreadExecutorTaskTimeoutTest` (12: the interrupt, the flag, the permit back, the reload, the wait for a permit is not counted, a library that clears the interrupt, a task that ignores it, no limit costs
  nothing, nothing is left in the table), `NioServerHttpRequestHandlerTaskTimeoutTest` (6, over real sockets: `504`, an exception that escapes, a normal answer after the limit is kept, and the failure of N-M1: three requests wait for
  a dependency, the fourth gets `429`, the three are answered `504`, the next one is `200`), `GrpcServerTaskTimeoutTest` (4, a real server: `DEADLINE_EXCEEDED`, also when the service reports the failure itself), `LdapAgentLimitsTest`
  (11, a directory server that hangs, over a real socket, `FakeLdapServer`: the timeouts, the time limit and the count limit that the server sees, a login, the limit of the connections, 20 logins against a directory server that does
  not answer with `ldap.maxConcurrent=5`: 5 wait for the connect timeout, 15 are turned away at once, the server saw 5 connections), `ConcurrencyLimiterTest` (4), `AuthConfigLdapLimitsTest` (5), `GrpcServerConfigTaskTimeoutTest` (6),
  `HttpExceptionHandlerTimeoutTest` (4), `NioConfigLimitsTest` and `ConfigTemplateKeysTest` (the keys). Each change was undone to see the tests fail: no table of the tasks (7 fail), no `504` (2), no alert suppression (1), no
  status of the gRPC call (3), the limit is not given to the executor (4), no JNDI timeouts (3: the bind and the search wait for ever, the test times out), no limit of the connections (2), no time limit and no count limit of a search (2).

### 🐛 REF284-NM3: an exception ended the thread that watches the config files, and the second event of a file that is written in two steps was dropped

- Symptom: `ConfigurationMonitor` runs one loop on a thread of the BackOffice executor, and the loop caught `IOException` only. An exception of the listener of the application (`AppLifecycleListener.onConfigChangeBefore`,
  `onConfigChangedAfter`), of `cfg.info()` (it serializes the config), of `HealthMonitor.pauseService` (the `pause` file), or an `Error` of a reload (a `NoClassDefFoundError` of a class of the new settings) went out of the loop and
  ended the thread. Nothing restarted it and nothing was logged, so the hot reload of every config file, and the `pause` file, stopped without a sign until the application was restarted. An overflow of the events of the operating
  system (`OVERFLOW`, its `context()` is null) was a `NullPointerException` in the loop: the same end.
  The second problem: an editor, `cp` and `kubectl cp` truncate a file and write it after that, two events. The first was reloaded at once, when the file was empty or not complete, and the second one came within
  `default.ConfigChangeMonitor.Throttle.Milliseconds` (`100`) of the first and was dropped, so the service kept the wrong settings until the next change of the file. (By the code the write of a reload itself, the encryption of a `DEC()`
  password, was dropped by the same throttle when the reload took less than the throttle, and loaded again when it did not.)
- Fix, in `ConfigurationMonitor` and in the reload task of `ConfigUtil`:
  1. The loop does not end because of an exception: every event is handled in its own `try` (`Throwable`), so is every reload, a failure is logged (ERROR, with the file) and the loop goes on. It ends, and says so in the log, only when the
     watch service is closed, when the thread is interrupted (it logged FATAL and went on: an interrupt did not stop it), or when the folder cannot be watched any more.
  2. The events of a config file are collected until the file has been quiet for `default.ConfigChangeMonitor.Throttle.Milliseconds` (the time that was the time after a reload in which the events were dropped is now the time before it;
     `100` ms by default; the option `-monitorInterval` of the command line sets it, its text said seconds, the value is milliseconds), then the file is reloaded once, with what it has by then. The `pause` file is not waited for.
  3. An event is a change only if the file is not as it was when it was loaded: its time or its content (SHA-256) is different. The second event of one write, and the events of the write that a reload did, are not changes; a `touch`
     is one (it is the way to reload a file that did not change). The content is compared because the time of a file is not exact (a file system keeps it in units of 2 s, 1 s, or of the tick of the clock, 16 ms on Windows), two writes
     of the same length that follow each other can have the same time: a first version of this fix compared the time and the length, and a test of it found the second write hidden. It is read for the config files only, they are small.
  4. The reload of a file that has a `DEC()` password writes the file (`ConfigUtil.updatePasswords`): `ConfigurationMonitor.ignoreOwnWrite(file)` tells the monitor that this is the version the reload loads, so it is not loaded a second
     time (that would send the "Config Changed" e-mails of `AppLifecycleHandler` twice). A change by somebody else while a reload runs is not lost, it is loaded when the reload is over.
  5. When the events overflow, the config files are compared with what was loaded and the `pause` file is read again.
  6. `ConfigUtil`: `onConfigChangeBefore` and the first dump of the config are inside the `try`: an exception of the listener is a failure of the reload, `onConfigChangedAfter` gets it as the cause and the settings are not changed; the
     `catch` is `Throwable` (an `Error` was not caught, and `onConfigChangedAfter` was told that the reload had worked). `BootConfig.info()` gives the reason when the config cannot be serialized, as `RedisConfig.info()` already did.
  The proposal of the audit, a trailing-edge debounce with the time of the file, was taken in its idea. Its code did not compare the version, so the write of a reload was loaded again, and it did not handle an overflow.
- Behavior change: a config file is reloaded `default.ConfigChangeMonitor.Throttle.Milliseconds` after its last change (it was reloaded at once, and the events of the next 100 ms were dropped); a listener that throws makes the reload
  fail (it ended the watcher).
- Not changed: the reload still reads the file twice, a temporary config checks it and then the real one is loaded (N-C1); the quiet time makes a write between the two reads much less likely.
- Test: `ConfigurationMonitorTest` (14, over a real folder and the `WatchService` of the operating system: a task that throws an exception, and one that throws an `Error`, do not end the watcher; truncate and write is one reload with
  the final content; a burst of 12 writes is one; two changes that are apart are two; a touch is a change and the event of the same version is not; a change that keeps the length and the time is still a change; the write of a reload is
  not loaded again, and one that is not announced is loaded once more and then it ends; a change while a reload runs is not lost; a file deleted before its quiet time is skipped; an overflow compares the files; the `pause` file is handled
  after a task that threw, without the quiet time; the end of the watcher; no tasks), `ConfigUtilReloadTest` (3: the listener that throws, an `Error`, a reload that encrypts a password is one reload), `BootConfigInfoTest`, `ConfigTemplateKeysTest`.
  Each change was undone to see the tests fail: no `try` around a reload (2 fail), no quiet time (4), no comparison with the loaded version (2), the write of a reload is not announced (2), a change during a reload is taken as loaded (2),
  no handling of an overflow (1), no content in the state of a file (1), the listener outside of the `try` (1), `catch (Exception)` (1), an `info()` that throws (1).

### 🐛 REF284-NM4: the dump of a config had the raw keys and values of its file (the `ENC` ciphertexts) in the logs and in the e-mails of every reload

- Symptom: `BootConfig.info()` serializes every field of the config. `BootConfig` has `protected final Properties props` (the whole file, as it was read) and `getProperties()`, and neither had `@JsonIgnore`: the dump had the file twice,
  as `"props"` and as `"properties"`. The decrypted fields are `@JsonIgnore` (nothing of them was in the dump), but every `ENC(...)` ciphertext of the file was, and so was every key that no field wraps in `ENC()` (a token, a URL with a
  password). The dump is written at the start (DEBUG), twice at every reload (WARN, `ConfigUtil`), and sent to `email.to.AppSupport` by `AppLifecycleHandler.onConfigChangeBefore` and `onConfigChangedAfter` ("Config Changed - before",
  "- after") for every reload. A ciphertext is as good as the password when the master password is the public `changeit` (N-C2).
  The `kmf` of `GrpcServerConfig`, `GrpcClientConfig` and `MqttClientConfig` had its `@JsonIgnore` commented out: 4.7 KB of the properties of the JSSE provider in every dump (no key material, noise).
  The audit said that the alert e-mail of Redis has the same dump. It does not: `RedisConfig.info()` has the file name, the nodes (`host:port`) and the times of the pool, no password, and `RedisConfig` has no `props` (checked with a PoC).
- Fix: `@JsonIgnore` on `BootConfig.props` and `getProperties()` (the method stays for the code that reads the properties) and on the three `kmf`. The logging is not changed: the dump is written at the same levels and sent in the same
  e-mails, without the raw file.
- Test: `BootConfigInfoTest` (4): the dump has the settings and not the ciphertext, the token, the keys, nor `props` and `properties`; `getProperties()` still has them; a config that cannot be serialized gives the reason (N-M3); and a test
  that goes over every config class of the framework and fails for a `KeyManagerFactory`, a `TrustManagerFactory`, an `Encrypted` field, or a store or alias password that is not `@JsonIgnore` (it names the field, it found the three `kmf`
  before the fix). Undone: `props` and `getProperties()` (1 fails), the `kmf` of the gRPC server (1 fails, it names `GrpcServerConfig.kmf`).

### REF284-NM5: the gRPC server had no limit of the calls of a connection, no limit of the `RST_STREAM` frames (HTTP/2 rapid reset), a handshake time of 2 minutes and no idle time

- Symptom: what the REST port has (a limit of the connections, the handshake time, the idle time, the times of the read and the write) did not reach the gRPC port. `gRpc.server.channel.*` had the options of the builder and all of them were
  "default if not set", the defaults of gRPC:
  - `maxConcurrentCallsPerConnection`: no limit. One connection could open as many calls as the server has places in its executor (`gRpc.server.BizExecutor.MaxSize`, `10000` by default), and take all of them: the places of the
    executor are the limit of the server, so one client was enough to refuse the others.
  - HTTP/2 rapid reset (CVE-2023-44487): `maxRstFramesPerWindow` is off (`MAX_RST_COUNT_DISABLED`). `HEADERS` and `RST_STREAM` again and again cost the client nothing, and every call goes through the interceptors and the executor.
  - The handshake: 120 s. The idle connection: `maxConnectionIdle` is off, it counts from the end of the last call or from the start of the connection, so a client that connects and does nothing kept its connection for ever (the ping of
    `keepAliveTime` does not close it while the client answers).
- Fix: `GrpcServerConfig`, keys of `gRpc.server.channel.*`, applied when the server starts (a change needs a restart), `0` = off (a SECURITY WARNING is logged), a value that gRPC would refuse fails the load, with the name of the key:
  - `maxConcurrentCallsPerConnection` (default `100`, RFC 9113 6.5.2: "no smaller than 100"): the calls that a connection has in progress, the client waits for a free place.
  - `maxRstFrames` (default `1000`) and `maxRstWindowSeconds` (default `30`): a connection that sends more `RST_STREAM` frames in the window is closed (`GOAWAY` `ENHANCE_YOUR_CALM`, `too_many_rststreams`). The proposal of the audit was `200`
    (the default of Netty for its own HTTP/2 servers); gRPC says that a client sends `RST_STREAM` when it cancels a call, so some are normal and a value that is too low closes the connection of a legitimate client, with its calls: `200` in
    30 s is 6 a second on one connection (a proxy that serves many clients through a few connections, or a client with a deadline for every call, can send more), `1000` is 33 a second (the rate of nghttp2), and an attack that resets
    thousands of calls a second is stopped by both.
  - `handshakeTimeoutSeconds` (default `10`, the same as `nio.server.ssl.HandshakeTimeoutSeconds`, it was `120`; blank = the gRPC default).
  - `maxConnectionIdleSeconds` (default `300`, it was never): the server sends a `GOAWAY` to a connection that has no call for that time, the client connects again when it needs it.
  The calls limit and the `RST_STREAM` limit are options of the Netty builder, applied to the builder of `grpc-netty-shaded` (the one that `GrpcServer` makes for plaintext, for the key store, and for the custom TLS); for another builder a
  WARN says that they are not applied (it would be a silent skip).
- Not done: the number of connections. The builder has no option for it, and a `ServerTransportFilter` sees a connection, it cannot refuse it. Limit it in the load balancer, with `iptables connlimit`, or with the limit of file
  descriptors, and keep `maxConnectionIdleSeconds` and the handshake time short.
- Behavior change: a client that has more than 100 calls in progress on one connection waits for a free place; a connection that sends more than 1000 `RST_STREAM` frames in 30 s is closed, with its calls; a connection that does not
  finish its handshake in 10 s is closed (it was 120 s); a connection with no call for 300 s gets a `GOAWAY` (it was never closed). A cfg file that has the keys of a limit with another value keeps it.
- Test: `GrpcServerConfigTransportLimitsTest` (17: the keys and the defaults, the values of the file, 7 values that gRPC would refuse, `0` and blank, what the builder gets: for any builder, and for the Netty builder by its fields; the builder
  that `Grpc.newServerBuilderForPort` makes is the Netty one) and `GrpcServerTransportLimitsTest` (6, a real server and real connections: 5 calls on one connection with a limit of 2 run two at a time and all of them end; with no limit all 5
  run; the default runs 100 of 130; a connection that sends 60 resets with a limit of 10 is closed, a `ServerTransportFilter` sees it, and the server answers another client; 5 resets are not counted; with no limit nothing is closed),
  `ConfigTemplateKeysTest` (the keys). Each change was undone to see the tests fail: the calls limit is not given to the builder (3 fail), the `RST_STREAM` limit is not given (2), the handshake time (2), the check of a negative calls
  limit (1), an idle time of 0 that is applied (1).

### 🐛 REF284-Minor1: `@CookieParam` took the request body as its value when the cookie was not in the request

- Symptom: `JaxRsRequestParameter.value()` returned `null` for a `@CookieParam` when the request had no `Cookie` header. When the header was there and had no cookie of that name, the loop ended without a `return` and the `switch`
  fell through to `case Body_JSON`: the request body was parsed as JSON and became the value of the parameter. `Cookie: other=1` with the body `"admin"` gave `@CookieParam("sid") String sid` the value `admin`; for a `Cookie`
  parameter the body was parsed into an interface, which failed (`400`, "Unknown request(JSON) body"). A controller that takes a session, a CSRF token or a role from a cookie was given what the client put in the body. Without
  the header, `@DefaultValue` and `@NotNull` were ignored (`null`).
- Fix: a cookie that is not in the request is handled like a value that is missing for the other parameters (`parse(null, defaultValue, ...)`): the `@DefaultValue`, or `400` (`BAD_REQUEST_MISSING_REQUIRED_FILED`) for a `@NotNull`
  parameter, else `null`; with the header or without it, and never the body.
- Behavior change: a `@NotNull @CookieParam` that is not in the request is a `400` (it was `null` without a `Cookie` header, and the body with other cookies); `@DefaultValue` is used when there is no `Cookie` header (it was `null`).
- Test: `JaxRsRequestParameterCookieTest` (11: the PoC of the audit, with the header and without it; the cookie that is there; the default value; an empty cookie; a required cookie; the body that is not JSON is not parsed; a `Cookie`
  object that is there, that is not there, with a default value, and required). Undone: the fall-through (8 fail).

### 🐛 REF284-Minor2: `@Log(maskDataFields)` masked only the first part of a JSON string value that has a quote or a backslash

- Symptom: the pattern of a JSON string (`FormatterUtil.getPattern`, `jsonString` and `jsonStringSanitized`) was `[^"]*`, up to the first quote. A value that has a quote has it as `\"` in the JSON, and in the text of the request
  that the log has it is escaped once more (`SecurityUtil.sanitizeCRLF` is `escapeJava`, it is applied to the body before it is put in the report): the mask stopped at the first quote and the rest of the value was written to the
  log. `{"password":"p@ss\"word-TAIL"}` was `{\"password\":\"***\"word-TAIL\"}` in the report. A password with a quote or a backslash is the common case of what `maskDataFields` is for; the response body had the same.
- Fix: both patterns know the escapes of a JSON string. In the JSON: `\"`, `\\`, `\n`, `\u00e9`... are a part of the value. In the text of the log: every quote is `\"`, every backslash is `\\`, a control character or a character
  that is not ASCII is `\n`, `\t`, `\uXXXX`, and a backslash of the JSON (two characters now) takes the character that it escapes with it. The quantifiers are possessive: the matcher does not go back and does not recurse for every character
  of the value (a value of 1.35 million characters is tested; the pattern that the audit proposed, `(?:[^"\\]|\\.)*`, gives a `StackOverflowError` on it). In the text of the log a value that is not closed (a body that is not valid JSON) is
  masked to the end of its line (the body is one line of the report, it was masked in part by luck: up to the first escaped quote); in the JSON itself nothing is known of where it ends and the text is not changed.
- The audit proposed to mask the raw body before `sanitizeCRLF` in `NioServerHttpRequestHandler`, and a pattern that knows the escapes of the JSON. Both patterns are fixed here and the callers are not changed: it is the same for every
  caller of `FormatterUtil.replaceDataField` (the report of a REST request, of a gRPC call, the code of an application), and the pattern of the audit is not used (it overflows the stack on a long value).
- Test: `FormatterUtilMaskEscapesTest` (8: the PoC of the audit; the escapes; a value that looks like JSON; the other fields and keys are not touched; spaces, an empty value, two occurrences; a value of 1.35 million characters; a
  value that is not closed; 4000 random values with every kind of escape, written in the several ways that JSON has: what is masked in the text of the log is the same as what the log has of the masked JSON) and
  `NioServerHttpRequestHandlerMaskDataFieldsTest` (3, the real handler over a real socket: the report that it writes has no part of the password of the request or of the response; the control, without the mask the report has them; a body that is not closed). Undone: the pattern of the text of the log (8 + 2 fail), the pattern of the JSON (8 + 1), the end of the line (1 + 1).

### 🐛 REF284-Minor3: the 413 for a request body over the limit was written out of the order of the responses of the connection

- Symptom: `HttpObjectAggregator` writes the `413` itself, from its place in the pipeline, and `HttpPipeliningHandler` (REF284-M3) is behind it: the write goes towards the socket and does not pass it. A client that sent `GET /slow` and a
  body that is too large in one write (HTTP/1.1 pipelining) got the `413` first and the response of `/slow` after it: it took the `413` for the answer to `/slow`, and the answer of `/slow` for the one to the other request. An
  `Expect: 100-continue` with a `Content-Length` over the limit got the `413` at once and the connection was closed after it, before the response of `/slow` could be written.
- Fix: `InOrderHttpObjectAggregator` (new, in `infra/netty/handler`) is the aggregator of `HttpNioChannelInitializer`. It writes nothing for a request that is over the limit: it hands over an empty request that has its method, its URI
  and its headers, and a `DecoderResult` that failed with `TooLongHttpContentException`. The request goes through `HttpPipeliningHandler` in its turn, and `NioServerHttpRequestHandler` answers it: `413` (`400` for the other failures of the
  decoding) with the limit in the error ("HTTP content length exceeded 65536 bytes."), and closes the connection, the rest of the body is still to come (the aggregator drops it as before). The same for a body that grows over the limit while it
  arrives (chunked) and for the `Expect: 100-continue` with a `Content-Length` over the limit.
- Not changed: `100 Continue` is still written at once (an interim response, the client reads it before any final response, whichever request it is for), and so is `417` (an `Expect` that is not `100-continue`).
- Behavior change: the `413` has the error of the server in its body (it had none) and the connection is closed after it (it was kept open for a keep-alive request that had a `Content-Length` over the limit).
- Test: `InOrderHttpObjectAggregatorTest` (9, `EmbeddedChannel` with the real codec, aggregator and pipelining handler: the PoC of the audit, nothing is written before the response of `/slow`, then the request is handed over; alone;
  the headers are kept; a body of the limit is accepted and one more is not; a chunked body; `Expect: 100-continue` over the limit; the `100 Continue` of a body that fits; and two that show what the aggregator of Netty does, for the record),
  `NioServerHttpRequestHandlerOversizedRequestTest` (4, the real handler over a real socket: the `413` after the response of `/slow`; alone, `413` and the close; a body of the limit is served and one byte more is `413`; a request that
  fits is not changed), `HttpNioChannelInitializerPipeliningTest` (the aggregator of the pipeline is this one). Undone: the aggregator of Netty is back (1 + 2 fail), the status `400` (3), the case of `Expect` (1).

### 🐛 REF284-Minor4: gRPC: the binary metadata (`*-bin`) of a call failed the call, and a header with several values kept the last one only

- Symptom: `GrpcServerInterceptor` copies the metadata of the request, and of the response, into `HttpHeaders` for the `SessionContext` of the call (the report of the call has them). It made the key of every entry with
  `Metadata.Key.of(key, ASCII_STRING_MARSHALLER)`, and gRPC refuses the name of a binary key for that (`IllegalArgumentException: ASCII header is named grpc-trace-bin. Only binary headers may end with -bin`), in `interceptCallEx`,
  outside the `try` of `interceptCall`: the call failed with `UNKNOWN`. `grpc-trace-bin`, which OpenCensus and OpenTelemetry send when the propagation is on, failed every call of that client. `Metadata.get` gives the last value of a key,
  so the other values of a header that has several were dropped.
- Fix: `GrpcServerInterceptor.copyAsciiMetadata`, for the request and for the response: the keys that end with `-bin` are skipped (binary data is not an HTTP header; the metadata that the client and the service have is not changed), and every
  value of a key is copied, in order.
- Test: `GrpcServerInterceptorMetadataTest` (4, a real server with the real interceptor, a client that sends metadata: `grpc-trace-bin` and another `-bin` key in the request; all the values of a header; the `-bin` key and the key with
  several values that an interceptor of the application adds to the response: the client gets them as the application made them, the session context has the text headers; a call without any is served as before). Undone: the loop of
  the request (2 fail), the loop of the response (1), the last value only (2).

### 🐛 REF284-Minor5: `EncryptionUtil.decrypt(...)`: the length in the header of a ciphertext was the size of an array

- Symptom: the two `decrypt` methods that read the header of a hybrid ciphertext (the metadata, the digest, the IV, the name of the key algorithm, the session key, each with a length of 4 bytes in front of it) did
  `new byte[dis.readInt()]` in 10 places. 8 bytes of input could declare 1.8 GiB: an `OutOfMemoryError` (an `Error`, the `catch (Exception)` of the caller does not catch it), a negative length was a `NegativeArraySizeException`, and a
  length that the data does not have was an `EOFException` with no message. The framework does not call these methods for the data of others (it decrypts the `ENC()` strings of its config files with another method), so it matters where an
  application decrypts a file or a packet that it gets from others.
- Fix: `readHeaderBlock` reads a block of the header: a length that is negative, or over 64 KiB (`MAX_HEADER_BLOCK_BYTES`; a block is a text of the metadata, or what an asymmetric key made of a digest, an IV, the name of a key algorithm or a
  session key: 2 KiB for RSA-16384, less for ML-KEM-1024) is an `IOException("corrupt ciphertext: the length of the digest is ...")`, before the array is made.
- Not changed: the format of the ciphertext. What was encrypted before is read as before.
- Test: `EncryptionUtilHeaderLengthTest` (56: each of the 5 blocks, in memory and in a file (the 10 places), with 5 lengths (`Integer.MAX_VALUE`, `-1`, `Integer.MIN_VALUE`, 1.8 GiB, the limit + 1); the 8 bytes of the audit; a block of the
  limit is read and one byte more is not; a ciphertext that ends in the header is an end of file as before; the 3 ways to encrypt (random session key, shared key, symmetric only) are read, in memory and from a file). `TestSecurity`
  (the hybrid encryption with the keys of the signature) is the regression of the format. Undone: no check (52 fail), no upper limit (32), no check of a negative length (20).

### REF284-Minor7: a `@Singleton` handler that is not `@ChannelHandler.Sharable` failed every connection but the first, and a gRPC server without a key store said nothing

- Symptom: 1. A handler of the application (`@Service(binding = ChannelHandler.class)`) that is a Guice singleton is one instance for every connection, and Netty adds a handler that is not `@ChannelHandler.Sharable` to one pipeline only.
  The first connection was served, every other one failed in `initChannel` with a `ChannelPipelineException` ("... is not a @Sharable handler, so can't be added or removed multiple times"): a message about Netty, at the second
  connection, and nothing at the start. 2. `GrpcServer` made a plaintext server when it had no `KeyManagerFactory` (`gRpc.server.ssl.KeyStore` is not set), with no line in the log.
- Fix: 1. `NioChannelInitializer.onServerStart` checks the handlers of the application (`checkSharable()`): a handler that is a singleton (by its Guice binding), and is not `@ChannelHandler.Sharable`, stops the startup with an
  `IllegalStateException`: the name of the handler, its class and its `@Service` type, and what to change. A handler that is not a singleton is not looked at, and not created (the constructor is the code of the application; the
  proposal of the audit made two instances of every handler to compare them). 2. `GrpcServer` logs a SECURITY WARNING with the address when it is plaintext; a server with a key store, in either way that it is made TLS, says nothing.
- Not changed: a handler that is not a singleton by its binding, and that a provider gives as the same instance every time, is not found by the check.
- Behavior change: an application that has a singleton handler that is not sharable does not start (it started, and served the first connection only).
- Test: `HttpNioChannelInitializerSharableCheckTest` (13: each of the 6 types of handler; a singleton that is sharable; a handler that is not a singleton is fine and is not created; an instance that is bound; a singleton of a provider
  method; a provider method that makes one for every connection; the failure in Netty that the check is for; no injector) and `GrpcServerPlaintextWarningTest` (3: no key store; TLS settings and no key store; a key store, the two ways: no
  message). Undone: no check (8 fail), the message at DEBUG (2).

### ♻️ REF284-5: the same steps of the shutdown were written several times, they are in one place now

- Change (no change of behavior, except the console messages below): the audit of the code of the shutdown found the same steps in several places. 1. `JExpressConfig.shutdown()` is a `default` method that does nothing:
  `BackOffice`, `MasterPassword`, `AuthConfig`, `SmtpClientConfig`, `MqttClientConfig` and `GrpcClientConfig` overrode it with an empty body. 2. `BootConfig.shutdownExecutor(what, executor)` stops an executor that still runs
  (`NioConfig`, `HttpClientConfig`, `GrpcServerConfig`). 3. `NettyShutdown` (package `org.summerboot.jexpress.infra.netty`) has the times and the three steps that `NioServer` and `NioChannelInitializer` repeated: stop a group
  (what it has queued runs first, at most `5` s), wait for the groups that were stopped together (one time of `6` s for all of them, it was `6` s for each one, one after the other), close the channels of a group and wait for
  them (`5` s). 4. `NioServer.serverChannels` is a `ChannelGroup`, like the connections (it was a `List<Channel>`, and every listener was closed and waited for (`5` s) after the one before).
- Behavior change: the console messages of the shutdown: `NioConfig` names the executor (`shutdown tpe: ...`), `HttpClientConfig` does not say `already shutdown tpe` any more, `GrpcServerConfig` and the handler executor of
  `NioChannelInitializer` say that they are stopped (they said nothing). The longest wait for the event loops is `6` s, it was `12` s, and a server with several listeners waits `5` s for all of them, it was `5` s for each.
- Not changed: the shutdown hooks of the JVM (about ten, they run at the same time and in no order) and the shutdown of the gRPC server (a fixed `5` s, no delay) are not a part of this change (they are
  REF284-R3M1 and REF284-R3M4).
- Test: `NettyShutdownTest` (6: a group that is null or stopped already; what is queued runs before the group stops; the groups that were stopped together are waited for with one time; nothing is waited for when there is
  nothing to wait for; the channels of a group are closed together; a null and an empty group), `BootConfigShutdownExecutorTest` (3), and the tests of REF284-M5 (`NioServerGracefulShutdownTest`, `ConnectionDrainTest`,
  `NioServerTransportSmokeTest`: the first and the last one get the listener of the server from the group now).

### 🐛 REF284-R3C1: a reload of the JPA config left a `SessionFactory` and its connection pool open, and closed the one in use at once (the transactions in progress were aborted)

- Symptom (audit round 3, R3-C1, [SECURITY-REVIEW-R3](security/SECURITY-REVIEW-R3.md)):
  1. The reload of a config file (`ConfigUtil`) tries the file on a temporary instance first (`temp.load(file, false)`), then loads the real one. `BootConfig.load(File, boolean)` calls `shutdown()` on the temporary
     instance when it is done. `JpaConfig` overrides that method and did not. So every reload of the JPA config built a `SessionFactory` and a HikariCP pool (`hibernate.hikari.minimumIdle` is `10` in the template) that
     nobody closed, and a few changes of the file used up the connections of the database (`max_connections`, shared by the nodes).
  2. The real instance then built its new `SessionFactory` and closed the one in use at once. HikariCP aborts the connections that are in use when it is closed, so the transactions in progress failed.
  3. `props` was not cleared: a key removed from the file stayed in the settings.
- Fix:
  1. `JpaConfig.load(File, boolean)`: an instance loaded with `isReal == false` is shut down when it is done (`finally`), as `BootConfig.load` does. The check of the file still builds a `SessionFactory`, so it still
     connects, and a file whose database cannot be reached is rejected before the config in use is touched. It is closed right after the check.
  2. `JpaHibernateConfig`: the `SessionFactory` that a reload replaces is not closed at once. A virtual thread (`JpaRetire.<config>`) closes it when its pool has no connection in use (HikariCP,
     `HikariPoolMXBean.getActiveConnections()`), between two limits:
     - not before `retireMinWait()` (`5` s), the time for an `EntityManager` taken just before the reload to get its connection;
     - at the latest after `retireMaxWait()` (`120` s, the default time limit of a task of the business executor). When the pool is not HikariCP, the connections in use are not known, and this whole time is waited for.

     `shutdown()` closes it at once. Both times are protected methods, so an application can change them in its subclass.
  3. `JpaHibernateConfig.newSessionFactory()` (the build, moved out of `buildEntityManagerFactory()`): when the build fails, the service registry is destroyed, and with it the pool that it may have started.
  4. `JpaConfig.load(File, String...)` clears `props` before it reads the file.

  The audit proposed to check the file without building a `SessionFactory`. This fix builds and closes one, as the other configs do, so that a database that cannot be reached is found before the config in use is changed.
- Behavior change:
  - After a reload, the replaced pool stays open next to the new one until its connections are back (most of the time right after `retireMinWait()`), and at most for `retireMaxWait()`.
  - The check of the file opens and closes a pool. It used to open one and never close it.
  - Logs: a WARN `the jpa SessionFactory is replaced due to config changed, the previous one is closed when the requests that use it are done` (it was `close current jpa connection due to config changed`), an INFO when
    the replaced one is closed, and a WARN when it is closed with connections still in use. The console prints `shutdown DB.SessionFactory` for the check of the file.
- Not changed:
  - An application that keeps the `SessionFactory` of `getSessionFactory()` (instead of calling `em()`) keeps using the replaced one. It is now closed `retireMaxWait()` after the reload at the latest (it was closed at once).
  - The other points of the hot reload (N-C1: the file is read twice) are not a part of this change.
- Test: `JpaHibernateConfigReloadTest` (9, with mocks of the `SessionFactory`):
  - the temporary instance closes what it built;
  - the instance in use keeps its `SessionFactory`;
  - the replaced one is closed when its connections are back, not before the minimum time, at the latest after the maximum time, and at once by `shutdown()` (not a second time);
  - a build that fails keeps the one in use;
  - a key removed from the file is gone from the settings;
  - the connections in use are read from HikariCP: `0` when the pool has not started, unknown for another pool.

  Each change was undone to see the tests fail:

  | Change undone | Tests that fail |
  |---|---|
  | no `shutdown()` of the temporary instance | 1 |
  | no `props.clear()` | 1 |
  | `shutdown()` does not close the replaced one | 1 |
  | no reading of HikariCP | 1 |
  | the replaced one closed at once | 3 |
  | no minimum time and no maximum time | 2 |

  The destruction of the registry of a build that fails is not covered by a test (it needs a database).

### 🐛 REF284-R3M2: a call of a remote service that failed sent the URI (and its query), the addresses of the host and the exception to the client

- Symptom (audit round 3, R3-M2, [SECURITY-REVIEW-R3](security/SECURITY-REVIEW-R3.md)):
  - `HttpRpcClient.buildError` wrote its message as the `errorDesc` of the `Err` that it put in the context. That happens with `updateContext`, which is `true` in the convenience `rpc(...)` methods of `RpcClient`.
  - The message has the URI of the remote service with its query, the addresses of the host, and the root exception, for example
    `3_rpc: HttpClient exception @https://inventory.internal:8443/v2/items?apiKey=…&acct=… [ips=[10.20.1.7, 10.20.1.8]]: java.net.ConnectException: Connection refused`.
  - When the remote service timed out, refused the connection, or failed the TLS handshake, the client got all of it in the body of the `502`, `503` or `504`: internal host names and addresses, paths, the API keys and
    account numbers of the query, and the Java exception.
- Fix (`HttpRpcClient.buildError`): the message is now the `internalInfo` of the `Err` (the fifth argument of its constructor), and the `errorDesc` is null.
  - `internalInfo` is `@JsonIgnore`, so it is not in the response.
  - It is in the log of the server: the report of the request (WARN for a status of 400 or more) prints every `Err` with `toStringEx(true)`, which has its `internalInfo`, its cause and the stack trace.
  - The client gets the error code and the `ref` of the request, which finds the report in the log.
  - This is the way `HttpExceptionHandler` already handles the errors of LDAP, of the database and of I/O.
- Behavior change: the response of a failed call has no `errorDesc` (`{"ref":…,"errors":[{"errorCode":…}]}`, a null is not serialized). An application or a client that read that text now gets only the error code and the
  HTTP status.
- Not changed:
  - The message is still in the memo of the call and in the exception that `rpc(...)` throws (`IOException`, `CancellationException`).
  - When the application does not catch that exception, `HttpExceptionHandler` answers with an `Err` that has no `errorDesc`. An application that puts its `getMessage()` in its own response still sends it to the client.
  - The URI and its query are in the log of the server as before (the memos and the report of the request), so an API key in a query is in that log.
  - The audit proposed a generic `errorDesc` ("Upstream service timeout"). There is none: the error code says it.
- Test: `HttpRpcClientErrorTest` (2: a remote service that cannot be reached (`502`), and one that does not answer in time (`504`), through a real `rpc(...)`). For each:
  - the `Err` has the code and no `errorDesc`;
  - the response has none of the host, the path, the query, `ips=`, `java.` or `rpc:`;
  - the report of the request has the URI and the addresses;
  - the exception to the caller has the message.

  Each change was undone to see the tests fail: the message as the `errorDesc` (2 fail); no `internalInfo` (2 fail: the report has no URI).

### 🐛 REF284-R3M1, REF284-R3M4: the hooks of the shutdown ran all at the same time (the resources were closed while the servers drained), and the gRPC server cut its calls after 5 s

- Symptom (audit round 3, R3-M1 and R3-M4, [SECURITY-REVIEW-R3](security/SECURITY-REVIEW-R3.md)):
  - The framework added about ten hooks to the JVM: the HTTP server (REF284-M5), the gRPC server (one for every `start()`, never removed), every config file that was loaded (`ConfigUtil`: JPA, Redis, the executors
    of the configs), every load of an `HttpClientConfig` (REF283-7), every connection of a `GrpcClient`, the BackOffice executor, the health monitor, the idle monitors, JMX, the application (`onApplicationStop`, only
    when it had a `PostOffice`), and Log4j had its own. The JVM starts all of them at the same time, in no order, and halts when they are done.
  - So while the HTTP server waited for the requests in progress (REF284-M5), the hooks of the configs closed the pool of the database and Redis, the HTTP and gRPC clients were shut down and Log4j stopped: the
    requests that the server waited for failed, and their logs were lost. `onApplicationStop` (it sends an e-mail) ran while the BackOffice executor was shut down.
  - R3-M4: the gRPC server had no drain. Its hook and `GrpcServer.shutdown()` stopped it, waited `5` s, and the JVM cut what was left, without a status for the client. Its ping did not say that the server was
    shutting down (only the HTTP ping answered `503`), and two calls of `shutdown()` at the same time could throw a `NullPointerException`.
  - The thread of the health monitor waited in `take()` (`shutdown()` did not stop it), and the thread that watches the config files waited for the next event until the JVM halted.
- Fix: `ShutdownCoordinator` (package `org.summerboot.jexpress.boot.lifecycle.app`) is the one hook of the JVM (`ShutdownHook.jExpress`). The components register a task in a phase. The phases run one after the
  other, and the tasks of a phase run at the same time:

  | Phase | What | Time limit |
  |---|---|---|
  | `ANNOUNCE` | the ping answers `503` (HTTP) and `UNAVAILABLE` (gRPC), the scheduler fires no new job (`standby()`), the idle monitors and the watcher of the config files stop | `5` s |
  | (delay) | `shutdown.DelaySeconds`, when there is something to drain: the servers keep serving | |
  | `DRAIN` | the HTTP server and the gRPC servers stop listening and answer what is in progress, the scheduler waits for the jobs that run (`shutdown(true)`) | `shutdown.TimeoutSeconds` + `10` s |
  | `APPLICATION` | `AppLifecycleListener.onApplicationStop` | `10` s |
  | `EXECUTORS` | the BackOffice executor does what it has (an e-mail) | `10` s |
  | `CLIENTS` | the HTTP clients (`HttpClientConfig`), the channels of the gRPC clients | `5` s |
  | `RESOURCES` | every config (`JExpressConfig.shutdown()`: JPA, Redis, the executors of the configs ...), the health monitor, JMX | `10` s |
  | `LOGGING` | Log4j (`LogManager.shutdown()`) | `5` s |

  - A task that is not done at the end of the time of its phase is interrupted and left behind, and the next phase starts.
  - The shutdown runs once. `ShutdownCoordinator.JVM.shutdown(reason)` runs it from the code (the hook is removed then), and a second call waits for the first one.
  - A registration with the same name replaces the one before: a config file that is loaded again, a client that connects again or a server that is started again has one task (each of them added a hook every time).
    `Registration.unregister()` removes it (a client that disconnects, a server that the application stops).
  - New keys in `boot.conf`, section `3.1 Graceful shutdown`, for all the servers: `shutdown.DelaySeconds` (default `0`) and `shutdown.TimeoutSeconds` (default `30`), a negative value fails the load. They
    replace `nio.server.Shutdown.DelaySeconds` and `nio.server.Shutdown.TimeoutSeconds` of REF284-M5 (not released).
  - gRPC (R3-M4): `GrpcServer.drain(timeoutMillis)`. The server stops listening, the calls in progress have `shutdown.TimeoutSeconds`, then they are cancelled (`shutdownNow()`: the client gets a status) and get `2` s
    more. A second caller waits for the first one. While the process shuts down, the ping (a method whose name ends with `/ping`) answers `UNAVAILABLE` `Service is shutting down`, and the other calls are served.
  - `NioServer`: the `DRAIN` phase stops it without a delay of its own (the delay was waited for once, for all the servers). The state "shutting down" stays until the process exits, because a gRPC server may
    still be draining.
  - Log4j: the framework sets `log4j2.shutdownHookEnabled=false` before Log4j starts (unless the command line sets it), and Log4j stops in the `LOGGING` phase. When Log4j was started before the framework (a
    static `Logger` in the main class), its hook is still on, and a WARN says to add `-Dlog4j2.shutdownHookEnabled=false` to the command line.
  - `HealthMonitor.shutdown()` stops its thread (`shutdownNow()`). `ConfigurationMonitor.stop()` closes the watcher of the config files.
- Behavior change:
  - The JVM exits when the phases are done: a few seconds when everything stops at once, at most `shutdown.DelaySeconds + shutdown.TimeoutSeconds + 55` s when nothing answers. **In Kubernetes keep
    `terminationGracePeriodSeconds` above `DelaySeconds + TimeoutSeconds + 15`**: its default `30` is the default `shutdown.TimeoutSeconds`, and the pod is killed before the resources are closed.
  - `GrpcServer.shutdown()` waits up to `shutdown.TimeoutSeconds` for the calls in progress (it waited `5` s and never cancelled them), then cancels them. It does not wait `shutdown.DelaySeconds`.
  - `onApplicationStop` is called after the servers drained, before the resources are closed, also when there is no `PostOffice`, and once for the process (the application that started last).
  - The scheduler: no job fires after the JVM is asked to stop, and a job that runs is waited for (it was cut when the JVM halted).
  - A key `nio.server.Shutdown.*` in `cfg_nio.properties` is ignored: use the keys of `boot.conf`.
  - Log4j writes the logs of the shutdown (its own hook is off).
  - The console has a line `ShutdownHook.jExpress: ...` for every phase (System.out), and a task that is late is on System.err.
- Not changed:
  - `SummerApplication.shutdown()` stops the servers, JMX and the scheduler of the application, as before (the HTTP server with the delay and the time of `boot.conf`). It is not the shutdown of the process, so an
    application can be started again in the same JVM: the tests of the applications call `unittest(...)` and `shutdown()` in every test class.
  - A hook that an application adds itself (`Runtime.addShutdownHook`) still runs at the same time as the shutdown of the process. Use `ShutdownCoordinator.JVM.register(phase, name, task)` instead.
  - `log4j2.xml.temp` is not changed: `shutdownHook="disable"` would only be in the files that are generated from now on, and the system property covers all of them.
- Test:
  - `ShutdownCoordinatorTest` (11): the phases run in their order; the tasks of a phase run at the same time and get the time of the requests; the delay is waited for before the servers stop listening, and
    not when there is nothing to drain; a task that does not end is interrupted after the time of its phase and the next phase starts; a task that fails does not stop the others; it runs once and a second call
    waits; a registration with the same name replaces the one before and can be unregistered; a registration after the start is not run; the hook of the JVM is added once and removed when the code shuts down;
    the phases of the health monitor and of the idle monitors.
  - `GrpcServerGracefulShutdownTest` (6, a real gRPC server and channel): a call in progress is answered before the server stops; a call that does not end is cancelled when the time is over; the `DRAIN` phase
    stops the server; the shutdown of the process waits for an application that is stopping the server; the ping answers `UNAVAILABLE` while the process shuts down and the other calls are served; a server
    that is started again has one registration.
  - `BackOfficeShutdownKeysTest` (4): the defaults, the values, a negative value of each key.
  - `ConfigurationMonitorTest` (+1): the shutdown of the process stops the watcher first, its thread is free and no file is reloaded after.
  - `NioServerGracefulShutdownTest`: the times are in `BackOffice`; the registration instead of the hook; the `DRAIN` phase shuts the business executor down and the state stays "shutting down".
  - `ConfigTemplateKeysTest` (+1, 1 changed) and `NioConfigLimitsTest` (4 changed): the keys are in `boot.conf`, not in `cfg_nio.properties`.

  Each change was undone to see the tests fail:

  | Change undone | Tests that fail |
  |---|---|
  | the phases in the reverse order | 2 |
  | no time limit: a late task is waited for | 1 |
  | a second call does not wait for the first one | 1 |
  | no delay | 1 |
  | no `shutdownNow()` after the time of the gRPC calls | 1 |
  | a second gRPC drain does not wait for the first one | 1 |
  | no `UNAVAILABLE` for the gRPC ping | 1 |
  | `NioServer` clears "shutting down" when the process stops it | 1 |
  | `ConfigurationMonitor.stop()` does not close the watcher | 1 |
  | the health monitor stopped in the `ANNOUNCE` phase | 1 |
  | no check of a negative time | 2 |

  Not covered by a test: the Log4j property (Log4j is started before the tests run), the `onApplicationStop` and scheduler registrations of `SummerApplication.start()`, and the shutdown of the JVM itself.
  Checked by hand with a program that loads `SummerSingularity` and calls `System.exit(0)`: Log4j has no hook of its own (`log4j2.shutdownHookEnabled=false`), the one hook runs the phases in their order (the
  `DRAIN` task gets the `30000` ms of `shutdown.TimeoutSeconds`), a line logged while the server drains is written, and Log4j stops last.

### 🐛 REF284-R3M5: a request whose answer failed twice, or that failed with an `Error`, got no answer, and its connection waited for the idle timeout

- Symptom (audit round 3, R3-M5, [SECURITY-REVIEW-R3](security/SECURITY-REVIEW-R3.md)): `NioServerHttpRequestHandler` answered a request whose service or answer failed with `catch (Exception)`, and with the same
  call (`NioHttpUtil.sendResponse`) and the same context again.
  1. An `Error` (`StackOverflowError`, `NoClassDefFoundError`, `ExceptionInInitializerError`, `AssertionError`, `OutOfMemoryError`) was not caught. The thread ended without an answer, the report of the request said
     `200` (the context had no error), and the stack trace went to `System.err` only.
  2. When the answer of the error failed too (the `beforeSendingError` of the application, the serialization of the error, a `ResponseEncoder`), the second exception left the catch block: no answer.
  3. What the failed attempt had put in the context was sent again: a file or data that could not be sent was sent again; the text of a service that failed after it set its answer was the body of the `500`; the data
     of such a service was sent with `200` (`sendData` always answers `200`).
  4. In cases 1 and 2 the client waited for the idle timeout of the connection (`nio.server.HttpIdleTimeoutSeconds`, `60` s), and so did the requests that it had pipelined behind it.
  5. Found while reproducing it: two endless recursions in `NioHttpUtil.sendFile`, each of them ending in a `StackOverflowError` (case 1), after thousands of checks of the file system and exceptions:
     - A file that passed the checks and could not be opened (`Too many open files`, a file that is locked or deleted after the check): the fallback `context.response((File) null, false)` does nothing, so the
       file was sent again, and again.
     - A missing file whose error page could not be written (a docroot that is read only, like a container with a read only file system), or whose error page failed the check too (a docroot in a hidden folder:
       the check refuses a path with `/.`): the error page was sent again, and again. A request for a file that does not exist was enough.
  6. On the event loop (the `429`, and the failure of the business executor) an exception of `beforeSendingError` closed the connection without an answer.

  The test below reproduced cases 1, 2, 5 and 6: no answer within 10 s.
- Fix:
  - `catch (Throwable)`. A `VirtualMachineError` other than a `StackOverflowError` (`OutOfMemoryError`, `InternalError`) is thrown again after the answer and the report, so the uncaught exception handler of the thread
    (and an application that exits on it) still gets it.
  - Every answer to a failure goes through `NioServerHttpRequestHandler.sendError(...)`: the `400` of an `IllegalArgumentException`, the `500` / `504` of a failure, the `429`, the failure of the business executor.
    1. It drops what the failed attempt left in the context (`NioHttpUtil.dropFailedAnswer`: the file, the data, the redirect, the text, and the `Content-Disposition` of a download).
    2. It sets the error: `504` when the task ran over its limit (`onServiceTimeout`, REF284-NM1), `500` otherwise.
    3. It sends it. When that throws, it sends the last resort.
  - `NioHttpUtil.sendLastResort(ctx, context, refHeaderName)` runs no code of the application, no serialization and no encoder:
    - the status of the error when it is a `4xx` or a `5xx`, with its standard reason, `500` otherwise;
    - the body `{"ref":"<the reference of the request>","errors":[{"errorDesc":"Internal Server Error"}]}`;
    - the default headers of the server, the header of the reference, `Content-Type: application/json`, `Connection: close`;
    - the connection is closed after it, and when even that cannot be written, it is closed.

    The failure of the answer is logged (ERROR with its stack trace, at most one per second, with the number of the others), it is a memo `lastResort` of the report of the request, and the report has the body that
    was sent.
  - `HttpPipeliningHandler`: a final response with `Connection: close` is the last one of the connection. The requests that wait behind it are released, they are not handed over (RFC 7230 6.6: the server MUST NOT
    process any further requests). They were handed over while the connection was being closed: the service ran, and its answer could not be written.
  - `NioHttpUtil.sendFile`:
    - the fallback of an `IOException` drops the file;
    - the fallback of the check sends the error page only when it is a file and is not the page that failed the check, otherwise the error as JSON;
    - the `ChunkedFile` is created before the head of the response is written, so nothing is written before an `IOException`.
- Behavior change:
  - An `Error` outside the controller: `500 Failed to serve client request`, the connection stays (it was no answer).
  - When the answer of the error fails: the last resort (it was no answer, and a wait of `60` s). `beforeSendingError` is not called for it, so what it does to the answers (masking, a wrapper) is not applied to it.
  - The `429` and the failure of the business executor: the last resort when `beforeSendingError` throws (it was the end of the connection without an answer).
  - A service that fails after it set its answer: the error (`500` / `504`), not its text (`500`) or its data (`200`).
  - A file that cannot be opened: `500 Failed to send file: <name>`, one error. A missing file without an error page that can be sent: the error as JSON (`404`, `403`). Both were a `StackOverflowError`, and no
    answer.
  - The error after a download that failed has no `Content-Disposition`.
  - After a response with `Connection: close` (the last resort, the `429` of `nio.server.BizExecutor.RejectedCloseConnection`, the answers while the server shuts down), the requests that the client pipelined behind
    it are not processed.
- Not changed:
  - The hooks of the application (`beforeSendingError`, `afterService`, `beforeLogging`, `afterLogging`) are called as before. An exception of `afterService` (after the answer) still ends the thread.
  - The handlers other than `NioServerHttpRequestHandler` (ping, upload, WebSocket) answer on their own. An exception of theirs closes the connection (REF284-M7).
  - The last resort is JSON, also for a client that asked for XML.
  - `SessionContext.response(byte[])` threw a `NullPointerException` (R3-m6): see REF284-R3Minor6. `NioHttpUtil.buildErrorFile` throws a `NullPointerException` when the version of the application is not set yet
    (`BackOffice.getVersionShort()`, before the application starts): not changed.
- Test:
  - `NioServerHttpRequestHandlerLastResortTest` (8, the real handler behind the real pipeline, over real sockets):
    - an `AssertionError` outside the controller is answered `500`, and the connection serves the next request;
    - a service that failed after it set its text, or its data, is answered with the error, not with its answer;
    - when the answer of the error fails too (two pipelined requests): the last resort `500` with the reference, the connection is closed at once, the second request is not processed, `beforeSendingError` was called
      twice (the error, the `500`) and not for the last resort;
    - the last resort keeps the `400` of the error;
    - a rejected request is answered `429` when `beforeSendingError` throws;
    - an `InternalError` is answered `500`, then the uncaught exception handler of the thread gets it;
    - a missing file whose error page cannot be written (the docroot is a file) is answered `404`, and the connection goes on;
    - a file that cannot be opened is answered `500` with one error (Windows: a file that the test holds open without sharing; skipped on the other platforms).
  - `NioHttpUtilLastResortTest` (3): the body, the headers, the end of the connection, what is put in the context; the status of the error, `500` for a status that is not an error, the standard reason for a status of
    the application; a reference that is not plain text is left out.
  - `HttpPipeliningHandlerTest` (+1): a response with `Connection: close`, a full one or the head of a streamed one, is the last one of the connection.

  Before the fix, the 7 tests of the first list that were written first all failed (no answer within 10 s). The test of the answer that a failed service set was written after; it fails when the drop is undone (below).
  Each change was undone to see the tests fail:

  | Change undone | Tests that fail |
  |---|---|
  | `catch (Exception)` | 2 |
  | the last resort is always `500` | 3 |
  | `HttpPipeliningHandler` does not look at `Connection: close` | 1 |
  | `Content-Disposition` is kept | 2 |
  | `sendError` does not drop what the failed attempt left | 1 |
  | the old fallback of the `IOException` of `sendFile` | 1 |
  | the old fallback of the check of `sendFile` | 1 |
  | a `VirtualMachineError` is not thrown again | 1 |
  | no last resort | 3 |
  | the last resort does not close the connection | 1 |
  | the `429` does not go through `sendError` | 1 |

  Not covered by a test: the failure of the business executor (the `500` on the event loop), and a `ChunkedFile` that fails after the file was opened.

### 🐛 REF284-R3Minor2: a reload left the replaced `HttpClient` open and aborted the requests in progress on it, a closed gRPC client was connected again and the calls in progress were cancelled, the load balancing that was removed stayed, two configs shared a scheme, a `unix://` target leaked event loops

- Symptom (audit round 3, R3-m2, [SECURITY-REVIEW-R3](security/SECURITY-REVIEW-R3.md)): the hook of every load was fixed by REF284-R3M1. What was left, and what the review of the fix found:
  1. `HttpClientConfig`: every load built an `HttpClient` and never closed the one that it replaced (the `old` of the code was the executor of the callbacks): its thread and its connections stayed until a GC, and
     `System.gc()` was called at every load for it. `updateBuilder(...)` did the same.
  2. The executor of the callbacks that a load replaced (another `HttpClient.responseCallback.executor.mode`, or `enabled=false`) was shut down at once. The JDK aborts a client whose executor rejects a task
     (`HttpClientImpl.onSubmitFailure`, JDK 25): the requests in progress on the replaced client failed (`RejectedExecutionException: HttpClient rejected a task`).
  3. `GrpcClientConfig`, a `unix://` target: every load (and every call of `initNettyChannelBuilder`) built a `MultiThreadIoEventLoopGroup(EpollIoHandler)` that nobody shut down (gRPC does not shut down a group
     that it is given): 2 x CPU event loops, each opens 3 file descriptors (epoll, eventfd, timerfd) when it is created, and a thread for a channel.
  4. `GrpcClient`: a reload connects the client again, and its channel was closed with `shutdownNow()`: the calls in progress were cancelled.
  5. `GrpcClient`: `close()` left the client in the listeners of its config (a `HashSet`): the next reload connected it again (a channel, a registration for the shutdown, its idle monitor), a client that the
     application dropped stayed for ever, a client created while a reload told the others failed the reload (`ConcurrentModificationException`), and a client whose stubs could not be built stopped it (the
     clients after it kept the old settings).
  6. `GrpcClientConfig.nameResolverProvider` is not a `@Config` field, it kept the provider of the load before: a reload that removed `gRpc.client.LoadBalancing.servers` registered it again, the channel went on
     with the servers that were removed and the target url was not used until a restart.
  7. gRPC takes the provider that was registered first for a scheme: two config files with the same `gRpc.client.LoadBalancing.scheme` (the default is `grpc`) sent the calls of both to the servers of one of them,
     and a reload of that one turned them to the other. The static `priority` was a counter of the loads that `BootLoadBalancerProvider.priority()` (always `0`) did not use.
  8. `HttpClientConfig` set `networkaddress.cache.ttl`, `networkaddress.cache.negative.ttl`, `jdk.httpclient.keepalive.timeout` and `jdk.httpclient.keepalive.timeout.h2` (properties of the JVM) where it checked
     them: a file that failed its check, and the check of a reload on a temporary instance, changed them. The JDK reads them once (`InetAddressCachePolicy`, `HttpClientImpl.KEEP_ALIVE_TIMEOUT`): a reload that
     changed one did nothing, and said nothing.
- Fix:
  1. `HttpClientConfig.retire(HttpClient)`: a virtual thread (`HttpClientRetire.<config>`) closes the client that a load or `updateBuilder` replaced: after `retireMinWait()` (`5` s, a request that read the client
     just before the reload is sent) `shutdown()`, no new request, the requests in progress and the bodies of their responses go on; at the latest after `retireMaxWait()` (`120` s) `shutdownNow()`. The CLIENTS
     phase of the shutdown of the process closes the client and the replaced ones at once (`closeClients()`). `System.gc()` is removed.
  2. An executor of the callbacks that a load replaces is shut down when no client uses it any more (`HttpClient.executor()`), and by the RESOURCES phase (`shutdown()`). `BootConfig.buildExecutor(..., overflow,
     shutdownReplaced)` (new): `false` does not shut down the executor (or the pool, when its queue changed) that it replaces.
  3. `GrpcClientConfig.udsEventLoopGroup()`: one group for the `unix://` channels of all the gRPC clients of the JVM, created for the first one, shut down in the RESOURCES phase (after the channels, closed in the
     CLIENTS phase), a new one after that.
  4. `GrpcClient.connect()` closes the channel that it replaces when its calls are done (`retire(ManagedChannel)`, the same times, `5` s and `120` s), the channel is registered for the CLIENTS phase until then.
     `disconnect()` and `close()` still close the channel at once.
  5. `GrpcClient` keeps its config: `close()` takes it off the listeners, `connect()` puts it back. A reload connects again only a client that is connected; another one uses the new settings when it connects. The
     listeners are a weak, synchronized set, the reload goes through a copy (`updateListeners`), and a client that fails is logged (WARN), the others get the new settings.
  6. Every load computes its provider (none without servers), unregisters the one of the load before, registers the new one.
  7. A scheme of the load balancing that another config file uses fails the load (also the check of a reload on a temporary instance): `gRpc.client.LoadBalancing.scheme=grpc is used by <the other file> too`.
     The scheme is held by the file (the temporary instance of a reload has the same file), released when the file does not use it any more and by `shutdown()`, which also unregisters the provider. The static
     `priority` and `GrpcClientConfig.getPriority()` are removed. The provider keeps the priority `0`: above the one of the DNS (`5`) its scheme would be the scheme of the targets without one, of all the
     channels of the JVM.
  8. The four properties are checked where they were, and set by the first real load after the check of the whole file. A reload that changes one does not set it, it logs a WARN
     (`jdk.httpclient.keepalive.timeout.h2=88: the JDK reads it once, 77 is in use until a restart`). The descriptions of the keys say it.
- Behavior change:
  - **Two config files of gRPC clients with the same `gRpc.client.LoadBalancing.scheme` and servers fail to load**, give each one its own scheme.
  - The `HttpClient` that a reload replaced is closed after `5` s at least: an application that keeps the client of `getHttpClient()` gets a closed one (`HttpRpcClient` reads it for every request).
  - A gRPC client that is not connected (never connected, disconnected, closed) is not connected by a reload. The calls in progress on the channel that a reload replaced are served.
  - A reload that changes one of the four properties of the JVM does not set it (the JDK did not use the new value), it logs a WARN.
  - API (source incompatible): `GrpcClientConfig.getPriority()` is removed. New: `BootConfig.buildExecutor(..., overflow, shutdownReplaced)`, `HttpClientConfig.retire`, `closeClients`, `retireMinWait`,
    `retireMaxWait`, `GrpcClient.retire`, `retireMinWait`, `retireMaxWait`, `GrpcClientConfig.updateListeners`, `udsEventLoopGroup()`, `UDS_EVENT_LOOP_GROUP_SHUTDOWN`.
- Not changed: the first load sets the four properties, as before; when the JDK has read one already (a DNS lookup, an `HttpClient` built before the load), the value of the file is not used, as before (set it on
  the command line). The epoll event loops are on Linux only, as before.
- Test:
  - `HttpClientConfigReloadTest` (10, the config loaded from a file, a real `HttpServer` of the JDK that holds a request): 5 reloads, the 5 replaced clients are closed; a request in progress on the replaced client is
    answered, then the client is closed; a request that does not end is aborted after the maximum time; a request that read the client just before the reload is sent; the executor that a new mode replaces, and the
    one that is turned off, are shut down after the client that uses it, its request is answered; `updateBuilder` retires; the CLIENTS phase closes the replaced client at once; a file that fails its check, and the
    check on a temporary instance, do not change the JVM; a reload that changes a property of the JVM keeps the value and logs that a restart is needed.
  - `GrpcClientConfigReloadTest` (18, the configs loaded from files, a real gRPC server that holds a call): a closed client is not connected again and its config does not keep it; a client that is not connected is
    not connected by a reload and connects with the new settings; a connected client is connected again; a closed client that connects again takes the reloads again; a client that fails does not keep the others
    from the new settings; a client created during a reload does not fail it; a client that the application dropped is not kept; a reload that removes the load balancing uses the target url again, one that changes
    the servers uses the new ones; a call in progress on the replaced channel is answered; a call started just after the reload on the replaced channel is served; a call that does not end is cancelled after the
    maximum time; the CLIENTS phase closes the replaced channel at once; `disconnect()` still closes at once; a second file with the same scheme fails to load and names the first; the reload of a file keeps its
    scheme; a scheme that a file does not use any more can be used by another; 10 loads do not change the default scheme of the JVM (`dns`).
  - `GrpcClientConfigUdsTest` (1, the factory of the group is replaced by one of NIO: epoll is on Linux only): 5 builds, one group; it is registered in the RESOURCES phase and stopped by it; a new one after that.

  | Change undone | Tests that fail |
  |---|---|
  | a replaced `HttpClient` is not retired (it was left open) | 8 (2 of them: the request in progress failed, `RejectedExecutionException: HttpClient rejected a task`) |
  | the executor that a new mode replaces is shut down at once | 1 (the request in progress failed) |
  | the executor that is turned off is shut down at once | 1 (the same) |
  | a replaced executor that no client uses is never shut down | 2 |
  | the CLIENTS phase does not close the replaced clients | 1 |
  | `updateBuilder` does not retire | 1 |
  | no minimum time (`shutdown()` at once) | 1 (`IOException: closed`) |
  | no `shutdownNow()` after the maximum time | 1 |
  | a group for every `unix://` builder | 1 (5 groups for 5 loads) |
  | the group is not registered for the RESOURCES phase | 1 |
  | a new connection closes the replaced channel with `shutdownNow()` | 3 (`UNAVAILABLE: Channel shutdown invoked`) |
  | no `shutdownNow()` of the replaced channel after the maximum time | 1 |
  | the replaced channel is not registered for the CLIENTS phase | 1 |
  | no minimum time for the replaced channel | 1 |
  | a reload connects every client | 1 |
  | `close()` does not take the client off its config | 1 |
  | the reload goes through the set itself | 1 (`ConcurrentModificationException`) |
  | a client that fails stops the reload | 1 |
  | a strong set (`HashSet`) | 1 |
  | `connect()` does not put the client back | 1 |
  | the provider of the load before is kept when the servers are removed (before the fix) | 1 (the channel went to the servers that were removed) |
  | no check of the scheme | 1 (before the fix, without the release either: 2, a third config went to the servers of the second) |
  | the scheme is held by the instance, not by the file | 2 (the check of a reload on a temporary instance failed) |
  | a scheme that a file does not use any more is kept | 1 |
  | `shutdown()` keeps the scheme | 1 |
  | `BootLoadBalancerProvider.priority()` above the one of the DNS (`10`) | 1 (the default scheme of the JVM was the scheme of the load balancing) |
  | the properties of the JVM set where they are checked (before the fix) | 1 (a file that failed its check set `jdk.httpclient.keepalive.timeout=77`) |
  | a reload sets them again (before the fix) | 1 (the property was `88`, the JDK used `77`) |
  | a reload that changes one says nothing | 1 |

### 🐛 REF284-R3Minor3: at the debug level, the body of every request went to the log as it was, and the `LoggingHandler` of Netty wrote all that the connections read and wrote

- Symptom (audit round 3, R3-m3, [SECURITY-REVIEW-R3](security/SECURITY-REVIEW-R3.md)): `NioHttpUtil.getHttpPostBodyString` logged the URI and the body of every request at the debug level, before the request was
  processed. With `NioHttpUtil` or the root logger at `DEBUG` (to look into a problem), the passwords of the logins, the tokens and the personal data of the bodies were written to the log as they were: without
  `sanitizeCRLF`, out of the reach of `@Log(requestBody = false)` and of `@Log(maskDataFields)`.

  Found when the fix was reviewed again (audit round 1, m-3): with its logger (`io.netty.handler.logging.LoggingHandler`) at `DEBUG`, the root logger at `DEBUG` too, `HttpNioChannelInitializer` adds the
  `LoggingHandler` of Netty to the pipeline, behind the TLS handler. It wrote a hex dump of all that a connection read and wrote: the requests and the responses as they are, with the `Authorization` header, the
  cookies, the tokens of the URLs and the passwords.
- Fix: the line is commented out. The body is in the report of the request, which applies `@Log` and the masking. The `LoggingHandler` logs the events of a connection and the size of what it reads and writes
  (`ByteBufFormat.SIMPLE`: `READ: 512B`), not the bytes.
- Behavior change: the log of the `LoggingHandler` has the sizes, there is no hex dump any more.
- Test:
  - `NioHttpUtilRequestBodyLogTest` (1: with the logger of `NioHttpUtil` at `DEBUG`, a body with a password is in no log event).
  - `HttpNioChannelInitializerLoggingTest` (1: with the logger of the `LoggingHandler` at `DEBUG`, the pipeline of the HTTP server has it; a request with a token in its URL, an `Authorization` header and a
    password, and a response with a cookie, are logged as `READ: 203B` and `WRITE: 77B`: no hex dump and no secret in any log event).

  | Change undone | Tests that fail |
  |---|---|
  | the line of `NioHttpUtil` is back | 1 |
  | the `LoggingHandler` writes a hex dump (`new LoggingHandler(LogLevel.DEBUG)`: the token of the URL, the token, the password and the cookie were in the log) | 1 |

### 🐛 REF284-R3Minor4: caller address filter: every entry was a regex too (the blacklist entry `1.2.3.4` blocked `11.2.3.4`), an IPv6 address in the blacklist did not block the caller, a network could not be written

- Symptom (audit round 3, R3-m4, [SECURITY-REVIEW-R3](security/SECURITY-REVIEW-R3.md)): `nio.server.filter.CallerAddress.Whitelist` / `Blacklist` (gRPC: `gRpc.server.filter.CallerAddress.*`) compared every
  entry with the text of the address of the caller, as it is and as a regex (REF283-19.3: the whole text for the whitelist, found anywhere in it for the blacklist):
  - the dot of a regex is any character: the blacklist entry `1.2.3.4` also blocked `11.2.3.4`, `1.2.3.45` and `21.2.3.4`, `10.0.0.*` blocked `110.0.0.5`;
  - the JDK writes an IPv6 address in its full form (`2001:db8:0:0:0:0:0:1`), a link-local one with its scope: the blacklist entry `2001:db8::1` was never equal to it, the caller was not blocked; the whitelist
    entry `::1` refused the local IPv6 connections; `[::1]` was a class of the characters `:` and `1`, it blocked nearly every address;
  - a network had to be a regex: `10.0.0.0/8` matched nothing, and nothing said so.
- Fix: `CallerAddressRules` (new, `util/net`) parses the entries when the config is loaded. An entry is of one kind, and it is compared in that one way:

  | Entry | Kind | Compared |
  |---|---|---|
  | `10.0.0.5`, `2001:db8::1`, `[::1]`, `fe80::1%eth0` | IP address | the address of the connection is that address: an IPv6 address whatever way it is written and without its scope, `::ffff:a.b.c.d` is the IPv4 address |
  | `10.0.0.0/8`, `2001:db8::/32`, `::ffff:10.0.0.0/104` | network (CIDR) | the address of the connection is in it |
  | `api.example.com` | host name | the name of the caller (option `HostName`, `AddrHostName` or `CanonicalHostName`) is that name, whatever the case |
  | `regex:<pattern>` | regex | the pattern matches the **whole** text of the address that the option gives (`HostAddress`: `10.0.0.5`, `2001:db8:0:0:0:0:0:1`), in the whitelist and in the blacklist |

  - Anything else fails the load of the config, with the key, the entry and the way to write it: `1.2.3.*` is the network `1.2.3.0/24`, `192\.168\.1\..*` is `192.168.1.0/24`, `10\.1\.1\.40` is `10.1.1.40`, `.*evil.*`
    is `regex:.*evil.*`. So do a network with a prefix length that is not valid (`10.0.0.0/33`), a regex that is not valid, and a host name with an option that does not look the name up (it would never match).
  - The addresses are in a hash map (a list of thousands of addresses is one lookup), the networks and the regexes are compared one after the other.
  - `GeoIpUtil.callerAddressFilter(...)` takes the parsed entries: a caller that an entry of the blacklist matches is blocked, then a caller that no entry of a whitelist matches. The text of the address is asked
    for once, and only when a host name or a regex needs it.
  - `ConnectionGuardHandler` (when the connection is accepted, before the TLS handshake): the address and network entries whatever the option is (they need no DNS lookup); the host name and regex entries too
    when the option needs no lookup, otherwise when the request is processed (a lookup would block the event loop): a caller that only they could block, or let in, passes there. With a lookup option nothing was
    filtered there.
  - `IpRange`: an IPv4-mapped network (`::ffff:10.0.0.0/104`) is the IPv4 network (`10.0.0.0/8`), it was refused. A prefix length out of `96`-`128` fails with the range of the IPv4-mapped form (it said
    "the prefix length of an IPv4 address is 0 to 32").
  - The load logs the entries by kind (INFO, `nio.server.filter.CallerAddress.Blacklist: 2 addresses, 1 network, 0 host names, 1 regex`; DEBUG, every entry with its kind).
- Behavior change (BREAKING, see the top of this version, with the table to rewrite the entries of 2.8.3):
  - an address entry is that address only: the blacklist entry `1.2.3.4` does not block `11.2.3.4`;
  - a regex is written `regex:<pattern>` and matches the whole address, in the blacklist too (`regex:.*evil.*` for a part);
  - an entry that is not an address, a network, a host name or `regex:` fails the load: the regexes of 2.8.3 (`192\.168\.1\..*`) are refused;
  - a host name entry is the name whatever the case (it was a regex, its dots were any character), and it needs a lookup option;
  - with a lookup option, an address or a network entry refuses the connection when it is accepted.
  - API (source incompatible): `GeoIpUtil.callerAddressFilter(SocketAddress, ..., option)` and `callerAddressFilter(String, ...)` take `CallerAddressRules` (`CallerAddressRules.parse(key, entries)`) instead of
    `Set<String>`. `NioConfig` and `GrpcServerConfig` have `getCallerAddressFilterWhitelistRules()` and `getCallerAddressFilterBlacklistRules()`.
- Not changed: the request filter (`nio.server.filter.Request.*`) and the JWT filters (`jwt.all.parse.filter.*`) still use `SecurityUtil.whitelistbalcklistilter` (REF283-19.3). The text of the address of an option
  (`GeoIpUtil.getAddress`).
- Test: `CallerAddressRulesTest` (14: `1.2.3.4` blocks that address only; an IPv6 address in any form; `[::1]` is not a regex; networks, with prefix lengths that are not a multiple of 8; the scope and the IPv4-mapped
  forms; a regex matches the whole address, with the text of the option; a host name whatever the case; both lists together; without a lookup the host names and regexes are left for later, the addresses are
  not; the entries that fail, with the way to write them; the kinds of the entries; a host name needs a lookup option; 20000 addresses; what an address literal is), `ConnectionGuardHandlerTest` (3 changed, +1: the
  address and network entries when the connection is accepted, every option), `NioConfigLimitsTest` (2: the entries are parsed when the cfg file is loaded; an entry that is not of a kind, or a host name without a
  lookup option, fails the load), `GrpcServerConfigExecutorTest`, `GrpcServerInterceptorStatusTest` and `NetworkTest` (changed to the new entries).

  | Change undone | Tests that fail |
  |---|---|
  | an address entry is a regex found anywhere in the address (2.8.3) | 12 |
  | a regex is found in the address (`find`) | 2 |
  | the IPv4-mapped address of a caller is not its IPv4 address | 1 |
  | the network `::ffff:10.0.0.0/104` is refused (the message says "of an IPv4 address is 0 to 32") | 2 |
  | a host name with its case | 1 |
  | the event loop asks for the name of the caller | 2 |
  | the event loop does not filter with a lookup option (before) | 1 |
  | an entry that is not of a kind is a host name | 3 |
  | a host name with an option that does not look it up | 3 |
  | the gRPC config does not parse the entries | 1 |
  | on the event loop, a caller that a host name of the whitelist could let in is refused | 2 |

### 🐛 REF284-R3Minor5: a thread of a pool kept the caller of its last request in its name: its next requests were logged in the name of that caller

- Symptom (audit round 3, R3-m5, [SECURITY-REVIEW-R3](security/SECURITY-REVIEW-R3.md)): `BootHttpRequestHandler.authenticationCheck` puts the caller in the name of the thread (`...-tid#<tenant>.uid#<uid>`,
  REF273-1) for the logs of the request, and nothing gave the name back. With `nio.server.BizExecutor.mode` `CPU`, `IO` or `Mixed` (a pool of platform threads), the next request of the thread that had no
  caller (anonymous, a ping, an authentication that failed) was logged with the uid of the last caller (`%t` of the log pattern): the logs gave that caller the requests of others, and had its uid in requests that
  were not its own. The default mode `VirtualThread` starts a thread for each request, it was not affected.
- Fix: `NioServerHttpRequestHandler`: the task of the request notes the name of its thread when it starts, and gives it back at its very end, after the report of the request.
- Behavior change: none for the logs of the request, its report included (they have the caller as before). The logs of the thread after the request have the name of the thread.
- Test: `NioServerHttpRequestHandlerThreadNameTest` (2, the real handler and the real `BootHttpRequestHandler.authenticationCheck` over a real socket: a login of a caller, then an anonymous request on the same
  connection, with a pool of one platform thread (`Mixed`, `1`/`1`: both requests run on the same thread) and with virtual threads: the login runs with `uid#`, the anonymous request without). Undone: the name is
  not given back (1 fails, `Mixed`).

### 🐛 REF284-R3Minor6: `SessionContext.response(byte[])` always threw a `NullPointerException`, and a `byte[]` was always sent as `application/octet-stream`

- Symptom (audit round 3, R3-m6, [SECURITY-REVIEW-R3](security/SECURITY-REVIEW-R3.md)):
  - `response(byte[])` reset the response first (`resetResponse(false)`: the content type and the name of the download are `null`), then put them in the headers. Netty refuses a header without a value: every call threw a
    `NullPointerException` (a `500` for the controller), and what the controller had set before (`contentType(...)`, `downloadFleName(...)`, `downloadMode(false)`) was dropped.
  - `NioHttpUtil.sendData` (the `byte[]` of `response(byte[])`, or returned by a JAX-RS method) always sent `Content-Type: application/octet-stream`, whatever the controller had set. It set `Content-Disposition`
    to the name of the download, which is `null` when the bytes are shown (`downloadMode(false)`): a `NullPointerException` too.
- Fix:
  - `response(byte[])`: `null` is no answer (the context is returned as it is, as for `response((File) null)`). The content type, the name of the download and the download mode that were set before are kept; the
    content type is `application/octet-stream` when there is none. `Content-Disposition` only for a download that has a name.
  - `sendData`: `Content-Type` is the content type of the context, `application/octet-stream` when there is none. `Content-Disposition` only for a download (`attachment;filename=<the reference of the request>` when
    it has no name, as before).
- Behavior change:
  - `response(byte[])` works.
  - **A JAX-RS method that returns a `byte[]` and sets a content type on the context (`context.contentType("image/png")`) is answered with that content type** (it was `application/octet-stream`). Without one:
    `application/octet-stream`, as before.
  - `downloadMode(false)` and a `byte[]`: shown, without `Content-Disposition` (it was a `NullPointerException`).
- Test: `SessionContextResponseBytesTest` (4, `sendData` into an `EmbeddedChannel`: a download of `application/octet-stream` named with the reference; the content type and the name that were set before are kept; bytes
  that are shown are not an attachment; `null` is no answer).

  | Change undone | Tests that fail |
  |---|---|
  | `sendData` does not take the content type of the context | 2 |
  | `response(byte[])` drops the content type that was set | 1 |
  | `Content-Disposition` when shown too | 1 |

### 🐛 REF284-R3Minor7: a multipart request that the HTTP codec could not read took a place of the uploads for ever, a refused upload said keep-alive, the chunk extensions of a body bought its time, one caller could take all the places of the uploads

- Symptom (audit round 3, R3-m7, [SECURITY-REVIEW-R3](security/SECURITY-REVIEW-R3.md)): when the HTTP codec of Netty cannot read the head of a request (two `Content-Length` that differ, `Content-Length` and
  `Transfer-Encoding` together, ...), it hands the head over with a `decoderResult` that failed, and drops every byte that the connection sends after it. `BootHttpFileUploadHandler` did not look at it:
  - A multipart request took a place of the uploads (`nio.server.webserver.upload.MaxConcurrent`, `100`) and waited for the end of a body that never came. The read timeout counts the bytes before the codec: a
    client that sent 1 KB/s of anything kept the place for ever. 100 such connections, and every upload of the server was `429`.
  - A part of the body that the codec could not read (a chunk size that is not valid) was taken for the end of the body: the upload was done with what had arrived (`onFileUploaded` with a file that is not the one that
    was sent).

  Found when the fix was reviewed again:
  - An upload that was refused before its body was read (the head that failed, the `400`, `401` and `413` of the precheck, the `429` of the limit, the `500` of an exception) was answered
    `Connection: keep-alive`, and its connection was closed a second later: a client that sent its next request on it lost that request (the codec had dropped it, or the close cut it).
  - The read timeout (`nio.server.HttpRequestReadTimeoutSeconds`, `HttpRequestReadMinBytesPerSecond`) counted the bytes of the connection, before the codec. A chunked body earns time with the chunk sizes, the chunk
    extensions (one line of up to `nio.server.HttpServerCodec.MaxInitialLineLength` bytes for every chunk) and the trailers: one byte of content and 2 KB of extensions a second kept an upload, and its place, for
    ever. Any request, not only an upload.
  - The places of the uploads were for all the callers together: one caller with uploads that send slowly took all of them.
- Fix:
  - `BootHttpFileUploadHandler.channelRead0`: a multipart request whose head failed: `400` (`NIO_FILE_UPLOAD_BAD_REQUEST`, "Invalid request") and the connection is closed, before the pre-check (no authentication)
    and before a place is taken; a part of the body that failed: `400`, the connection is closed, the upload is dropped (its place goes back, its temp files are deleted).
  - `BootHttpFileUploadHandler.answerAndClose(ctx)` (`rejectAndClose` and the precheck use it): the answer says `Connection: close`, nothing more is read from the connection (the rest of the body, and a request that a
    client sends anyway, are dropped), and the connection is closed a second after the answer is written (the client is still sending the body: a close at once can reset the connection before it has read the
    answer). `NioHttpUtil.sendResponseAndCloseLater(...)` and `NioHttpUtil.closeLater(channel, millis)` are new. A precheck of the application that answers on its own and returns `0` still has its connection
    closed a second later.
  - `HttpRequestReadTimeoutHandler`: the bytes of the connection are counted until the head of the request is decoded, then the content of its body (`END_OF_REQUEST`, behind the codec, tells it the head and the
    content). The chunk sizes, the chunk extensions, the trailers and the bytes that the codec drops after a request that it could not decode do not extend the time.
  - `nio.server.webserver.upload.MaxConcurrentPerCaller` (new, default `10`, `0` = unlimited): the most uploads in progress of one caller (its tenant and its uid: `callerKey(Caller)`, it can be overridden), within
    `MaxConcurrent`. An upload above it is answered `429` ("Too many uploads in progress for the caller") and its connection is closed. Not per address: an upload holds its connection, and pipelined uploads are
    refused (REF284-M3), so `nio.server.MaxConnectionsPerAddress` already limits the uploads of an address.
- Behavior change:
  - A multipart request whose head failed is answered `400` and the connection closed (it was no answer; the place was kept as long as the client sent bytes, else until the read timeout).
  - An upload refused before its body is read says `Connection: close` (it said keep-alive), and a request that the client sends after it on the same connection is not answered (the connection ends).
  - **A caller has at most `10` uploads in progress** (`429` above): raise `nio.server.webserver.upload.MaxConcurrentPerCaller` for an integration that uploads many files at the same time with the same credentials.
  - The body of a request has to arrive at `HttpRequestReadMinBytesPerSecond` bytes of content a second: a chunked body made of many tiny chunks (or with long chunk extensions) that is slower than that in content
    is closed after `HttpRequestReadTimeoutSeconds`.
- Not changed: the answers of an upload that fails after its body started (the `413` of a file over the size, the `400` of a body that is not multipart, the `500` of `onFileUploaded`) keep the connection, as
  before. `PipelinedUploadGuard` (REF284-M3) closes the connection a second after the responses that it owes, they say keep-alive (the requests that they answer were not refused).
- Test:
  - `BootHttpFileUploadHandlerLimitsTest` (+7): a multipart head that failed is answered `400` at once, is not authenticated and takes no place; a part of the body that failed is `400`, the upload is not done; two
    `Content-Length` that differ, through the real `HttpServerCodec`: `400` and the close; a refused upload says `Connection: close` and a request that follows on the connection is not read; the `401`, `413` and
    `400` of the precheck say `Connection: close` and the connection is closed a second later; a precheck of the application that answers on its own still has its connection closed; the uploads of a caller are
    limited (`429`, `Connection: close`), another caller has its own places, a place goes back when the upload ends, `0` = unlimited.
  - `HttpRequestReadTimeoutHandlerTest` (+3): 2007 bytes a second of a chunked body with one byte of content is closed after the time; a chunked body at the minimum speed of content is never cut; the bytes that
    the codec drops after a head that it could not read do not extend the time.
  - `NioConfigLimitsTest`: the default, the value, `-1` fails the load, `0`.

  | Change undone | Tests that fail |
  |---|---|
  | the head is not checked | 3 (one is the test of the limit of the uploads: the place was never given back) |
  | the parts of the body are not checked | 1 |
  | a refusal says keep-alive | 3 |
  | the connection is closed at once after the answer | 11 |
  | what follows a refusal is read | 1 |
  | the `401` of the precheck says keep-alive | 1 |
  | a precheck of the application that answers on its own: the connection is not closed | 1 |
  | the bytes of the connection are counted in the body | 3 |
  | no limit per caller | 1 |
  | the place of the caller is not given back | 3 |
  | a negative `MaxConcurrentPerCaller` is accepted | 1 |

### 🐛 REF284-R3Minor9: the drain of the HTTP server: an interrupted thread spun, an answer could be cut by the close, a connection after the shutdown created the executors again

- Symptom (audit round 3, R3-m9, [SECURITY-REVIEW-R3](security/SECURITY-REVIEW-R3.md)), three details of the drain of REF284-M5 / REF284-5:
  1. `sleepQuietly` set the interrupt again at once. When the thread that shut the server down had been interrupted, every next sleep of the drain returned at once: the loop spun to the end of the drain
     (`shutdown.TimeoutSeconds`), and every round gave the event loop of every busy connection a task (a busy CPU, the queues of the event loops filled up).
  2. The thread of a request marked its end (`HttpIdleStateHandler.requestEnded`) as soon as it had handed its answer over, while the write of the answer was still a task in the queue of the event loop. A
     round of the drain that ran on the event loop between the two saw the connection idle and closed it: the client got the end of the connection instead of the answer.
  3. A connection that was accepted before the server stopped listening, and initialized after `NioChannelInitializer.shutdown()`, created the TLS executor and the handler executor again (lazy getters), and
     nobody stopped them.
- Fix:
  1. The drain (`NioServer.drain(ChannelGroup, timeout, poll)`) notes an interrupt and goes on to its deadline; the interrupt is set again when it is over.
  2. `HttpIdleStateHandler.requestEndedAfterTheAnswer(ctx)`: the end of the request is a task that is queued behind the writes of the answer (on the event loop when the thread is the event loop or the executor of
     the handler, else through the executor of the handler, then the event loop; at once when an executor refuses it, it is stopped). `NioServerHttpRequestHandler` (the end of the task of the business executor) and
     `BootHttpFileUploadHandler` (the end of an upload, it runs on the handler executor) use it. The 429 and the failure of the business executor are written on the event loop, before any other task: not changed.
  3. `NioChannelInitializer`: after `shutdown()`, until the server starts again (`initSSL`), a new connection is closed in `initChannel`, and the getters of the executors create nothing (the TLS tasks and the handlers
     would run on the event loop).
- Behavior change:
  1. None in time: the drain lasted to its deadline before too, it does not spin any more.
  2. A connection whose answer is still in a queue is closed after the answer, at the next round of the drain.
  3. A connection that is initialized after the shutdown is closed without an answer (it was given a pipeline, with executors that nobody stopped).
- Test: `NioServerDrainDetailsTest` (3: an interrupted thread drains to the end of its time, a round per poll, and the interrupt is set again; the real handler over a real socket, the event loop is held busy while a round of the
  drain and the answer are queued behind it: the answer arrives, the end of the request is marked after it, the next round closes the connection; a connection that is initialized after the shutdown is closed and
  creates no executor, and the server serves again when it starts again).

  | Change undone | Tests that fail |
  |---|---|
  | the interrupt is set again at once (40871 rounds in 100 ms) | 1 |
  | the end is marked at once | 1 (the client gets the end of the connection, no answer) |
  | `initChannel` does not check the shutdown | 1 |

  R3-m1 (the authorization of the WebSocket) and R3-m8 (the size of the body of an RPC response) are not handled, by decision. R3-m2 is handled by REF284-R3Minor2 (above).

## Version 2.8.3 (2026-12-15)

## ⚠️ BREAKING CHANGES in 2.8.3 - read before upgrading

- ** `EncryptorUtil` renamed to `EncryptionUtil`
- **JWT lifetime is limited (`jwt.parse.maxTtl.minutes`, default `21600` = 15 days)**: every parsed JWT (own and other issuers) must carry `exp`, and `exp - iat` must not exceed
  the limit (no `iat`: measured from now), otherwise `JwtAuthException` is thrown. Tokens without `exp` are no longer accepted. Set the value above your longest token lifetime, or
  `0` to disable (not recommended, logs a warning). Custom `JwtAgent` implementations must accept the
  max TTL as the 5th parameter of `init(...)` and call `JwtClaims.check(...)` in `parse(...)`, see [ADR-0002](adr/0002-jwt-agent-multi-issuer.md).




- **Expired / not yet valid X.509 certificate files are rejected at load time** (`EncryptionUtil.loadPublicKey`, used for JWT public keys and `jwt.issuers.file` channels):
  startup fails with `CertificateExpiredException` / `CertificateNotYetValidException`. Renew the certificate, or use a `-----BEGIN PUBLIC KEY-----` file instead.
- **JWKS / JWT hardening**: JWKS keys that are RSA < 2048 or > 8192 bits, have an even / < 3 / > 32-bit exponent, or EC points not on the curve are skipped; the Nimbus ML-DSA
  verifier rejects tokens with an unknown `crit` header; `JwtAgentFactory` no longer runs static initializers of configured classes that are not a `JwtAgent`.
- **Default TLS cipher suites changed (REF283-11)** when `ssl.CipherSuites` is not set: `SecurityUtil.CIPHER_SUITES` (TLS 1.3 + TLS 1.2 ECDHE GCM/ChaCha20 only) now applies to the HTTP
  server (replaces Netty's `Http2SecurityUtil.CIPHERS`), the gRPC server/client, the HTTP client and the MQTT client (they used the JDK/library defaults before). Peers that need CBC or
  static-RSA suites must be upgraded, or set `ssl.CipherSuites` explicitly (the gRPC client keeps its `ssl.ciphers` key).
- **Token blacklist keys changed** to `iss|jti` (or `iss|sha256:<token hash>` when `jti` is missing): old blacklist entries (plain `jti`) no longer match, and `tenantId/userId`
  are parsed from `jti` only for own tokens.




- **`count.algorithm.SecretKey.iteration` default `310000` → `600000`** (PBKDF2-HMAC-SHA256, OWASP). The value feeds the AES key derivation of
  `EncryptionUtil.encrypt/decrypt(password, ...)` and of
  every `ENC(...)` config value, so anything encrypted with the old default can no longer be decrypted and fails with `javax.crypto.AEADBadTagException: Tag mismatch`.
    - Keep existing data working: set `count.algorithm.SecretKey.iteration=310000` in `boot.conf` (any explicitly configured value is unaffected), or
    - re-encrypt all `ENC(...)` values and encrypted files with the new default. Values encrypted with 600000 cannot be decrypted by older versions.
    - Also verify `algorithm.SecretKey`, `length.algorithm.SecretKey.Bits`, `length.algorithm.SecretKey.Salt.Bits` and the master password are the same as when the data was
      encrypted.
- **`algorithm.Asymmetric` default `RSA` → `ML-KEM-1024`**: asymmetric encryption that relied on the default now uses ML-KEM and cannot decrypt RSA-encrypted data. Set
  `algorithm.Asymmetric=RSA`
  explicitly to keep using existing RSA key pairs (`transformation.Asymmetric` only applies to RSA). Loading existing key files auto-detects the algorithm from the key itself and
  is not affected.
- **`LdapAgent` password algorithm is per instance (REF283-V5-04)**: the static `LdapAgent.PASSWORD_ALGORITHM` (2.8.2: `SHA3-256`) is removed and `LdapAgent.generateSSHA(String)` is an instance method
  now, it uses the
  algorithm of the agent. Give the algorithm to the new constructor `LdapAgent(cfg, baseDN, isAD, tenantGroupName, passwordAlgorithm)`, or call the static
  `LdapAgent.generateSSHA(password, algorithm)`. Without an
  algorithm the new `boot.conf` key `algorithm.PasswordDigest` (section 5.2, default `PBKDF2-SHA256`) is used, and `ldap.PasswordAlgorithm` of the auth cfg file (the algorithm of `LdapAgent.build()`)
  is blank by default now.
- **`boot.conf` key `algorithm.Messagedigest` is renamed to `algorithm.MessageDigest`** (section 5.2, default `SHA3-256`). The keys are case-sensitive, the old name is not read any more: if you set
  it, rename it, otherwise the
  default `SHA3-256` is used for `EncryptionUtil.md5(...)` and the digest of the hybrid encryption.
- **Runtime requires JDK 25.0.5+** for the post-quantum TLS group `X25519MLKEM768` (see REF283-3).
- **JWT API no longer exposes jjwt types** (`JwtAgent` replaces direct `JwtUtil` use; `JwtUtil` is kept only as a deprecated reference and is no longer initialized by
  `AuthConfig`):
    - `Authenticator.toJwt(Caller, String)` now returns `JwtClaimsBuilder` instead of `io.jsonwebtoken.JwtBuilder`: replace `Jwts.builder().id(..).claim(..).audience().add(..)`
      with
      `new JwtClaimsBuilder().id(..).claim(..).audience(..)`.
    - `AuthenticatorListener.onLogout(Claims, ...)` now takes `JwtClaims` instead of `io.jsonwebtoken.Claims`; `BootAuthenticator.parseJWT/fromJwt` use `JwtClaims` as well.
    - Use `AuthConfig.cfg.getJwtAgent()` (`sign`, `parse`, `generateHmacKey`, ...) instead of the static `JwtUtil` methods.
    - ✨ New `AuthConfig` setting `jwt.impl` (default `jjwt`): `jjwt`, `nimbus` (HMAC/RSA/EC/ML-DSA, needs `com.nimbusds:nimbus-jose-jwt` on the classpath), or the fully qualified
      class name of your own `JwtAgent` implementation.
    - ✨ N
      New `AuthConfig` setting `jwt.issuers.file`: a JSON file of other trusted issuers (channels) for verifying external tokens. `iss` is a whitelist (unknown `iss` is rejected;
      no `iss`
      or `iss` = `jwt.issuer` keeps using the default keys), each channel restricts `algorithms` (RS/PS/ES only) and optional `allowedKids`, and gets its keys from public key /
      X.509 certificate
      files and/or an https JWKS endpoint, given directly or by OIDC discovery (`"discovery": true` or `"discoveryUrl"`) (cached, refreshed on unknown `kid` with a cooldown, a
      failed fetch only logs a warning and is retried). See [jwt-issuers-sample.md](adr/0002-jwt-issuers-sample.md)
      for the full sample and field reference, [ADR-0002](adr/0002-jwt-agent-multi-issuer.md) for the design (`JwtAgent` replaces `JwtUtil`, jjwt/Nimbus switch, multi-issuer,
      comparison with Spring Security), and [jwt-multi-issuer.md](adr/0002-jwt-multi-issuer.md) ([中文](adr/0002-jwt-multi-issuer_zh-CN.md)) for usage and benefits.

### 🐛 REF283-1: Jackson 3 deserialization: restore Jackson 2 constructor selection (default constructor + setters)

- ✨ **New config `jackson.deserialization.preferDefaultConstructor`** (BackOffice, `etc/boot.conf`, default `true`): when a class has both a default constructor and a public
  multi-arg constructor and
  `javac -parameters` is enabled, Jackson 3 picks the multi-arg constructor by parameter names (missing JSON properties become `null`/`0`, field initializers are lost), while
  Jackson 2 and jExpress
  before 2.7.5 used the default constructor + setters.
    - `true` (default): default constructor + setters (Jackson 2 behavior)
    - `false`: Jackson 3 behavior
    - Not affected: records, classes without a default constructor, and constructors annotated with `@JsonCreator`
    - Applied via `ConstructorDetector.withAllowImplicitWithDefaultConstructor(...)` in `BeanUtil` JSON/XML mappers

### 🐛 REF283-2: HttpClient proxy returns 407 for HTTPS via authenticating proxy (regression since 2.7.4)

- 🔧 **Default of `jdk.http.auth.tunneling.disabledSchemes` restored to empty** (`HttpClientConfig`): since 2.7.4 (#366) the default was `Basic`, which disables Basic proxy
  authentication when
  tunneling HTTPS through an authenticating proxy (JDK default since 8u111), so requests failed with `407 Proxy Authentication Required`. Up to 2.7.3 the framework always set it to
  an empty string.
    - Default is now empty (Basic enabled), same as 2.6.x / 2.7.3
    - Set it to `Basic` to restore the JDK behavior (disable Basic)
    - Updated the config description to state the default and valid values

### REF283-3: Post-quantum hardening - Security patch, requires JDK 25.0.5+ (Tested on Eclipse Temurin 25.0.5+)

- 📐 REF283-3 to REF283-6 are decided together in [ADR-0003](adr/0003-post-quantum-hardening.md) ([中文](adr/0003-post-quantum-hardening_zh-CN.md)).

### REF283-4: Post-quantum hardening - Add a handshake-complete listener that logs when a peer negotiates TLS 1.2 or lower.

### REF283-5: Post-quantum hardening (follow-up of REF283-3)

- 🔧 **Legacy crypto warning + `algorithm.RejectLegacy`** (BackOffice, default `false`): startup logs a SECURITY WARNING for MD5/SHA-1 digest, DES/3DES/Blowfish/RC4/RC2, ECB/CBC
  modes, RSA PKCS1Padding
  or SHA-1 OAEP, PBKDF2WithHmacSHA1; `true` makes it a config error. Defaults are unaffected.
- 🔧 **New config `tls.RequirePostQuantumGroup`** (BackOffice, default `false`): when `true`, startup fails if `X25519MLKEM768` is not effective for a JDK-TLS component (HTTP/gRPC
  server with
  `ssl.Provider=JDK`, HTTP/MQTT/LDAP clients), e.g. JDK < 25.0.5 or `ssl.Groups` without it. Not checked for the OPENSSL provider.
- 🔒 `EncryptionUtil` hybrid decrypt compares the message digest with `MessageDigest.isEqual` (constant time).
- 🔧 **`jwt.asymmetric.ParsingKeyPwd` / `ParsingKeyAlias`** (AuthConfig, both optional): keystore password and alias for a `.p12`/`.pfx`/`.jks` `ParsingKeyFile`; the password falls
  back to
  `SigningKeyPwd` when blank, and a missing password now fails with a clear message.




- 🔒 **`PqcKemUtil.encrypt`**: the ML-KEM secret now goes through HKDF-SHA256 (salt = header) before it becomes the AES key (envelope VERSION 2); VERSION 1 envelopes are still
  decryptable.
- 🔒 **Encrypt-then-sign identity binding**: `encryptAndSign(recipientPub, senderPriv, senderPub, data)` / `decryptAndVerify(recipientPriv, recipientPub, senderVerifyKey, signed)`
  authenticate
  the SHA-256 fingerprints of both public keys as AES-GCM AAD, so signature stripping and re-signing, or redirecting an envelope to another recipient, fails.
  ⚠️ The old 3-argument `encryptAndSign` / `decryptAndVerify` were replaced; envelopes made with them cannot be verified by the new methods.




- 🔧 **Native ML-KEM / ML-DSA**: `PqcKemUtil` (KEM, key generation, sender signature) and `MlDsaJwsAlgorithm` now use the JDK 24+ provider when available and keep BouncyCastle as
  the fallback for older
  JDKs; envelopes and signatures stay interoperable between both. The ML-KEM / ML-DSA parameter set is read from the key OID.
- 🔧 **Two-level key check**: weak keys (RSA < 3072, EC < 384) log a WARN; every other classical keystore key (RSA/EC/EdDSA) logs an INFO that it is quantum-vulnerable regardless of
  size.




- 🔧 **Default `algorithm.Asymmetric` changed from `RSA` to `ML-KEM-1024`** (fallback when a key's algorithm cannot be detected). ⚠️ To keep RSA key pairs for encryption set
  `algorithm.Asymmetric=RSA`;
  `transformation.Asymmetric` (RSA-OAEP) applies to RSA only.
- ✨ **Key algorithm auto-detection**: `EncryptionUtil.loadPublicKey/loadPrivateKey` without an explicit algorithm now detect RSA/EC/Ed25519/ML-KEM/ML-DSA from the key's own OID (`detectKeyAlgorithm`);
  `algorithm.Asymmetric` is only the fallback, so ML-DSA JWT keys no longer need it. New `loadPublicKey(PKCS12|JKS, file, password, alias)` reads the certificate public key from a
  real keystore.




- 🐛 **ML-KEM / ML-DSA keys loaded from files**: on JDK 24+ the JDK provider returns keys named just `ML-KEM`/`ML-DSA`, which caused `InvalidKeyException` (e.g.
  `algorithm.Asymmetric=ML-KEM-1024`). `PqcKemUtil` and `MlDsaJwsAlgorithm` now re-import such keys into BouncyCastle and detect the parameter set from the key.
- ✨ **TLSv1.2 removed from defaults**: `ssl.Protocols` (NIO server, gRPC client) now defaults to `TLSv1.3` only, so TLSv1.2 downgrade cannot bypass the ML-KEM hybrid key exchange.
  ⚠️ Peers that only support TLSv1.2 can no longer connect; to restore legacy compatibility explicitly set `ssl.Protocols=TLSv1.2, TLSv1.3`.
- ✨ **Key strength check**: a warning is logged for keystore entries with RSA < 3072 bits or EC < 384 bits (quantum-vulnerable); plan migration to ML-DSA (FIPS 204) when the TLS
  stack supports it.
- 🔧 `EncryptionUtil.generateKeyPair`: fixed typo `EDSA`, now supports `Ed25519`, `Ed448`, `EdDSA`; `DSA` is rejected; unsupported EC sizes throw instead of silently falling back to
  P-256; `generateKeyPairEC()` defaults to P-384.
- 🔧 `SslUtil` uses `KeyManagerFactory.getDefaultAlgorithm()` instead of the legacy `SunX509`; trust managers now use `PKIX` (verified by `TlsLoopbackTest`).
- ✨ **JWT ML-DSA**: `MlDsaJwsAlgorithm` (ML-DSA-44/65/87), `JwtUtil.buildParser(Key)`; `createJWT` auto-selects ML-DSA for ML-DSA keys; `AuthConfig` builds its parser with it.
- ✨ `PqcKemUtil`: defaults to ML-KEM-1024, hybrid ML-KEM + X25519 (`encryptHybrid`/`decryptHybrid`), sender authentication (`encryptAndSign`/`decryptAndVerify`).
- 🔧 Shared `BcProvider`; `EncryptionUtil` falls back to BouncyCastle `KeyFactory` for ML-DSA/ML-KEM keys on JDK < 24; one-time warning when RSA is used for asymmetric encryption.
- 🔧 Default `ssl.Provider` changed from `OPENSSL` to `JDK` (NIO server, gRPC server/client); `OPENSSL` stays optional (needs netty-tcnative). `ssl.Groups` is now also applied by
  the NIO server with the JDK provider (gRPC still needs `OPENSSL`).
- 🔧 TLS uniformity: LDAP now has `ldap.ssl.Groups` (applied to all LDAP socket factories); requesting `ssl.Provider=OPENSSL` without netty-tcnative now fails fast instead of an
  obscure error; the HTTP server logs provider/protocol/cipher per handshake.
- 🐛 gRPC server/client failed with `ssl.Provider=JDK` ("JDK provider does not support NPN_AND_ALPN"): the ALPN config is now chosen to match the configured provider. Added
  `GrpcTlsProviderMatrixTest` (server x client provider matrix) and `GrpcTlsBench` (benchmark, `src/test`).
- 🐛 `HttpClientConfig` `ssl.Groups` was silently ignored: `java.net.http.HttpClient` drops `SSLParameters.namedGroups`. Groups are now applied by an SSLContext/SSLEngine wrapper
  (`SslUtil.withNamedGroups`). Added `HttpClientNioServerMatrixTest` (HttpClient x NioServer JDK/OPENSSL).
- 🐛 `HttpClientConfig` with only a truststore (no client keystore) ignored both the truststore and `ssl.Groups`, because `SslUtil.buildSSLContext` returns null without key
  managers. An SSLContext is now built from the truststore alone.
- ✨ gRPC server: new `ssl.Protocols`, `ssl.Groups`, `ssl.Provider` settings (same semantics as the NIO server), and it now binds to the configured address when TLS is on.
- ✨ **gRPC `ssl.Groups` now also applies with `ssl.Provider=JDK`** (default): the groups are set on every SSLEngine through a `DelegatingSslContext` (`SslUtil.buildGrpcContext`),
  previously they were
  silently ignored unless `OPENSSL`. Covered by `GrpcTlsProviderMatrixTest.testJdkHybridGroupOnly`.
- ✨ **Startup log of the effective key exchange groups** (`SslUtil.logEffectiveGroups`) for HTTP server, HTTP/MQTT/LDAP/gRPC clients: it probes the running JDK, logs configured vs
  effective groups,
  and warns when `X25519MLKEM768` is not usable (JDK older than 25.0.5) or not enabled by `ssl.Groups`.

### REF283-6: Post-quantum hardening - lists configured legacy/weak algorithms (not a quantum issue, but part of the same crypto hygiene).

### REF283-7: HttpClientConfig added shutdown hook to close the underlying HttpClient when the JVM exits, preventing resource leaks and ensuring proper cleanup of resources.

### REF283-8: HttpClientConfig： Identified the following bug: the `ssl.Groups` configuration in `HttpClientConfig` was not taking effect.

### REF283-9: JWT: added Nimbus JOSE + JWT support (HMAC/RSA/EC, ML-DSA added later) via `jwt.impl=nimbus` and `com.nimbusds:nimbus-jose-jwt` on the classpath. The default is still `jjwt`.

### REF283-10: `SecureRandom.getInstanceStrong()` removed (it may block at startup on low-entropy hosts such as containers/VMs)

- `SslUtil.buildSSLContext` and `HttpClientConfig` now call `SSLContext.init(..., null)` (JDK default CSPRNG); `EncryptionUtil.generateSymmetricKey` uses the shared `new SecureRandom()`.
  The strength is the same, no configuration change is needed.

### REF283-11: `SecurityUtil.CIPHER_SUITES` is now really applied (it was defined but never used) - TLS 1.3 + TLS 1.2 forward-secret AEAD suites only

- ✨ New config `ssl.CipherSuites` (CSV, empty = the secure default) for `HttpClientConfig`, `GrpcServerConfig`, `MqttClientConfig` and LDAP (`ldap.ssl.CipherSuites` in `AuthConfig`); `NioConfig`
  already had it, `GrpcClientConfig` keeps `ssl.ciphers`.
  The default list also gained the TLS 1.2 `ECDHE_*_CHACHA20_POLY1305` suites.
- Netty/gRPC use `SupportedCipherSuiteFilter`; JDK-based clients (HTTP, MQTT, LDAP) keep only the suites supported by the JDK and log the ignored ones, so an unknown name never fails a handshake.
- LDAP: `LdapSslConnectionFactory1..6` got `init(kmf, tmf, protocol, cipherSuites, groups)`; `AuthConfig` calls it first and falls back to the older `init` signatures for custom factories (those get
  the secure default only if they delegate to `SslConnectionFactory(sf, cipherSuites, groups)`).
- Behavior change when not configured: see the BREAKING section.

### REF283-12

`JwksKeyProvider` no longer does network I/O inside a `synchronized` block.

- Keys are an immutable snapshot read without a lock; only one thread refreshes (`ReentrantLock`), the others keep using the cached keys.
- Callers wait (bounded by 2 × (connect + read) timeout) only when there are no usable keys yet.
- Behavior change: right after a key rotation, a thread that loses the refresh race may see the new `kid` as unknown once.
- `HttpJwksFetcher` now also bounds the response body read by `readTimeout`.

### REF283-13

`HttpClientConfig` `hostnameVerification=false` sets the JVM-wide `jdk.internal.httpclient.disableHostnameVerification` (affects every `java.net.http.HttpClient`, including the JWKS/OIDC fetcher). It
is now logged as a `WARN`.

- `hostnameVerification=true` no longer overwrites an operator-supplied `-Djdk.internal.httpclient.disableHostnameVerification=true` (a warning is logged instead). (The property name was first written
  as `jdk.internal.http.*`, see REF283-16.7.)

### REF283-14

Authorization per JWT issuer channel (`jwt.issuers.file`), see ADR-0002.

- New optional fields per channel: `audience`, `groupsClaim` (default is `jwt.groupsClaim`, `groups`), `allowedGroups`, `groupMapping`. When `audience` is set, a token whose `aud` does not contain it
  is rejected.
- New `AuthConfig` setting `jwt.groupsClaim` (section 2. JWT, default `groups`, never blank or `aud`): the groups claim of this service's own tokens and the default `groupsClaim` of every channel
  (`AuthConfig.getJwtGroupsClaim()`; `JwtIssuerConfig.DEFAULT_GROUPS_CLAIM` is only its default value).
- BREAKING: the `aud` of a token of another issuer is no longer used as groups. Groups come from `groupsClaim` and only the `allowedGroups` / `groupMapping` ones are granted, so configure them or the
  caller has no group.
- BREAKING: the groups granted by `allowedGroups` get the channel `groupPrefix` (default `<name>.`, `""` for none): `Reader` of channel `partnerA` is `partnerA.Reader` in `roles.<role>.groups`, so it
  cannot
  collide with a local group or with another channel. `groupMapping` targets are used as they are, own tokens are not prefixed. With the default prefix the channel `name` must not contain `.`, and a
  non-empty `groupPrefix` must be unique among the channels, otherwise the loader fails.
- Own tokens: `toJwt` writes the groups to the `groups` claim only (never to `aud`), `fromJwt` reads it. The temporary read-only switch `jwt.copyAudToGroupsClaim` (in `AuthConfig`,
  `isJwtCopyAudToGroupsClaim()`,
  default `false`) makes `fromJwt` also read the groups from `aud`, turn it on only until the old tokens have expired.
- BREAKING: `jwt.groupsClaim` and `jwt.copyAudToGroupsClaim` moved from `BackOffice` (section 5.7, removed) to `AuthConfig`; `BootAuthenticator.COPY_AUD_TO_GROUPS_CLAIM` is removed and
  `JwtIssuerConfigLoader.load/parse` and `MultiIssuerJwtAgent.create(JwtAgent, String, File)` take the default groups claim.

### REF283-15

Values taken from a token (`iss`, `kid`, `alg`, `jti`, and the message of the JWT parser) are no longer put into exception messages and logs as they are: control characters (CR/LF...) are replaced by
`?` and the value is cut to 100 characters (300 for a parser message), see `JwtAuthException.safe`. This prevents log forging and log bloating by unverified tokens.

### REF283-16

Security audit fixes (findings #1 to #12).

- REF283-16.1 BREAKING: `roles.<role>.users` (matched by `sub`/uid) now applies only to tokens issued by this service. Callers of an external channel get roles only through `allowedGroups` /
  `groupMapping` (`User.usersRoleMappingEnabled`, see ADR-0002).
- REF283-16.2 BREAKING: `audience` is mandatory for every channel of `jwt.issuers.file`, the loader fails with a clear error if it is missing or blank. Explicit opt-out: `"audienceRequired": false` on
  the channel (logs a `WARN`).
- REF283-16.3 `HttpClientConfig`: proxy credentials are supplied by a `java.net.Authenticator` that answers proxy challenges only, `Proxy-Authorization` is never added to the default request headers
  (it leaked to the origin through the CONNECT tunnel). BREAKING: `authStrategy=HEADER` now logs a `WARN` and behaves as `AUTHENTICATOR`. `jdk.http.auth.tunneling.disabledSchemes` is set only when the
  operator has not set it. It must be set before the first use of `HttpClient.Builder` (e.g. `sslParameters()`): the JDK reads it only once, in the static init of its `HttpClient` `Utils` class, and a
  later value is ignored, so the proxy answers HTTPS (CONNECT) with `407` and the `Authenticator` is never called (REF283-16.6 exposed this by always calling `sslParameters()`).
- REF283-16.4 `LdapAgent`: a blank username or an empty password is rejected centrally (no anonymous/unauthenticated bind); `AuthenticatorListener.onLoginRejected/onLoginUserNotFound` now receive
  `LdapAgent.MASKED_PASSWORD` instead of the plaintext password (signature unchanged); a `WARN` is logged when LDAP SSL is not configured (clear-text simple bind); `tenantGroupName` is escaped in all
  LDAP filters.
- REF283-16.5 `BootAuthenticator.oneTimeTokenAuthenticate` returns right after a failed authorization, no one-time token is generated or cached.
- REF283-16.6 BREAKING: `HttpClientConfig` without keystore/truststore now also builds the hardened `SSLContext`/`SSLParameters` (`TLSv1.3` only, `CIPHER_SUITES`, `ssl.Groups`) on the JDK default
  trust store, previously the JDK defaults were used.
- REF283-16.7 The JDK property is `jdk.internal.httpclient.disableHostnameVerification` (verified in the `java.net.http` sources, empty value means true);
  `jdk.internal.http.disableHostnameVerification` was ignored by the JDK. Warn-only semantics unchanged. The JDK reads it once at class load, so use `-D` for a reliable effect. Numbering: hostname
  verification is REF283-13, the JWKS lock is REF283-12 (already consistent in code).
- REF283-16.8 OIDC discovery: `jwks_uri` must be on the host of the issuer / `discoveryUrl`, or on the same registrable domain (dot-boundary suffix match), or on a host of the optional
  `jwks.jwksHostAllowList`; otherwise discovery fails.
- REF283-16.9 `BootHttpFileUploadHandler`: the client file name is sanitized (`SecurityUtil.sanitizeFileName`: no path, control or special characters, no leading dot) before `onFileUploaded`, the raw
  name is in `originalFileName`; chunks after an oversize reset are dropped instead of forwarded; `Thread.sleep` on the event loop replaced by a scheduled close.
- REF283-16.10 `AuthTokenCacheLocalImpl`: verify-and-destroy of a one-time token is atomic (`SimpleLocalCacheImpl.getAndDelete`), a token can be redeemed once. `BootCacheRedisImpl` now implements
  `oneTimeTokenPut` (`PSETEX`) and `oneTimeTokenVerifyAndDestroy` (atomic `GETDEL`).
- REF283-16.11 `NioHttpUtil.sendWebResource`: the docroot check compares `Path` elements (`Path.startsWith`) of canonical paths instead of strings.
- REF283-16.12 Minor: (a) `SecurityUtil.sanitizeFilePath` removes traversal until stable; (b) `SslUtil.InsecureTrustManager` has no usage in this repository but stays public (API compatibility), it
  now logs a `WARN` when exercised; (c) `roles.*` keys are validated, an invalid key/type is a config error instead of an `ArrayIndexOutOfBounds`/`IllegalArgumentException`; (d) non-numeric `exp`/
  `nbf` raise `JwtAuthException`; (e) null-safe `cause.toString()` in `NioServerHttpRequestHandler`; (f) removed the commented-out JDK SSL block in `NioChannelInitializer`; (g) Redis `blacklist` with
  a TTL <= 0 logs `ERROR` and blacklists for 1 day instead of silently doing nothing; (h) the 3-arg and 4-arg `SslConnectionFactory` constructors apply the hardened cipher suites (REF283-11) as the
  5-arg one does.

### REF283-17

The logging is initialized by `SummerSingularity.initLogger` (`LogManager.getLogger`), any Log4j call before it (a static `Logger` initializer or a log call while the configs are loading) breaks the
logging of the whole framework. Code added by REF283-9 to REF283-16 was doing that, in the worst case with a `NullPointerException` (`BootConfig.logger` is assigned only at the end of `load`).

- New `org.summerboot.jexpress.boot.config.DeferredLog`: queues the messages (max 1000 per instance) and does not touch Log4j until `DeferredLog.enableAll()`, which `SummerSingularity` calls right
  after the logger is initialized; later messages are logged directly. Use it instead of a static `Logger` in classes that are used while the configs are loading.
- New `BootConfig.warnAfterLoad(message, params...)`: log a warning from `loadCustomizedConfigs` (never use `logger` there). Applied to the `jwt.acceptedMaxTtl=0` warning (`AuthConfig`), the proxy
  warnings (`HttpClientConfig`) and the `TrustAll` warning (`GrpcClientConfig`).
- Switched to `DeferredLog`: `SslUtil`, `LdapAgent`, `MultiIssuerJwtAgent`, `JwtIssuerConfigLoader`, `JwksKeyProvider` and the REF283-5 quantum warning of `EncryptionUtil`.
- Known remaining: `RedisConfig` still creates its static `Logger` eagerly (not introduced by REF283-9 to REF283-16).
- If `SummerSingularity` is not used (library or unit test usage), the queued messages are not logged unless `DeferredLog.enableAll()` is called.

### REF283-18

Security review v3 fixes.

- REF283-18.1 `LdapAgent.createUser`, `replaceO` and `replaceOU` build a DN, the values are now escaped with `escapeDN` instead of the search-filter `escapeQuery`.
  Follow-up (security review v4): `SecurityUtil.escapeDN` no longer adds a backslash for a leading `#` or a trailing space (the final `trim()` left it dangling, so it escaped the next comma and merged
  the RDNs)
  and removes NUL too, its result never contains a backslash. `createUser` sanitizes the `uid` once (`escapeDN` + `escapeQuery`) and uses it for the existence check, the DN and the `uid` attribute
  (the check used to
  look for another name than the one that was created), rejects an empty `uid`, and no longer ignores `NameAlreadyBoundException` (it returned the DN of an entry that exists and was not created with
  the given
  password). `replaceO` / `replaceOU` take the new value literally (a `$` threw `IllegalArgumentException`). New `SecurityUtil.escapeLDAPFilterValue` (RFC 4515, nothing is removed) is used by
  `getUserRoleGroups`, so the groups of a DN with an escaped comma (`CN=Smith\, John,...`) are found again instead of being dropped.
- REF283-18.2 `NioServerHttpRequestHandler`: the request and response headers listed in the new `BackOffice` setting `logging.http.sensitiveHeaders` (section 5.7, default `Authorization`,
  `Proxy-Authorization`, `Cookie`, `Set-Cookie`, `X-API-KEY`, `X-AuthToken`; `BootConstants.SENSITIVE_HEADERS`) are masked in the access log even when
  `verboseReqHeader` / `verboseRespHeader` is on (also in the FATAL error logs); the original headers are not changed. Debug mode still logs everything.
  Follow-up (security review v4): `X-AuthToken` (the JWT of the login response) is in the default list; the response headers of the `HttpRpcClient` calls (`rpc.3resp` memo) are masked with the same
  list (the request and response bodies of the RPC memos are logged as before); an empty value, which was loaded as null and caused a `NullPointerException` while logging, now means that no header is
  masked
  and logs a warning at startup.
- REF283-18.3 `BootHttpFileUploadHandler`: `reset()` also clears `params`, `caller` and `originalFileName`, and it runs at the start of every request, so nothing of the previous request on a
  keep-alive
  connection is passed to `onFileUploaded`.
- REF283-18.4 BREAKING: `UrlSanitizer.cleanPathTraversal` decoded the path up to 5 times and `NioServerHttpRequestHandler` then decoded it once more (`QueryStringDecoder.path()`) after the
  traversal check, so a path encoded 6 times (`%25252525252e`) passed the check and became `..` afterwards. Now the path is decoded exactly once, a path that still contains `%` afterwards (double
  encoding, invalid escape, a literal `%` must be sent as `%25` and is rejected too) is rejected with `400`, and the handler uses the checked `cleanPath` as it is, only the query string is
  decoded by `QueryStringDecoder` (an encoded `?` in the path can no longer move the query boundary). New `BackOffice` setting `url.allowEncodedPercentInPath` (section 5.7, default `false`,
  `BootConstants.ALLOW_ENCODED_PERCENT_IN_PATH`): `true` accepts a literal `%` sent as `%25` in the path (kept literal, never decoded again).
- REF283-18.5 `MultiIssuerJwtAgent.create(...)` only logged a warning for a channel without `audience`, so a config built in code could accept tokens issued for other services. Now it throws
  `IllegalArgumentException` unless the new `JwtIssuerConfig.audienceRequired` is `false` (default `true`, the 6-arg constructor too; the explicit opt-out still logs a warning).
  `JwtIssuerConfigLoader` passes
  its `audienceRequired` key into this field. The canonical constructor of the record `JwtIssuerConfig` gains `boolean audienceRequired` after `audience` (2.8.3 is not released, no migration needed).
- REF283-18.6 BREAKING: the tokens issued by this service had no `aud`, so services sharing a key accepted each other's tokens. New `AuthConfig` key `jwt.audience` (default: the value of `jwt.issuer`;
  startup fails
  if both are blank): `BootAuthenticator.toJwt` writes it as `aud`, and `MultiIssuerJwtAgent.parse` rejects an own token (no `iss`, or `iss` = `jwt.issuer`) whose `aud` does not contain it.
  `AuthConfig` now always
  wraps the agent with `MultiIssuerJwtAgent`, also without `jwt.issuers.file`. Tokens issued before the upgrade have no `aud` and are rejected, callers must log in again; an override of
  `Authenticator.toJwt`
  must keep the `aud`.
- REF283-18.7 BREAKING: a WebSocket one-time token was not bound to the `wsURI` it was authorized for (`oneTimeTokenAuthorize(wsURI, ...)`), so a caller allowed at `/ws/public` could redeem it at
  `/ws/admin`.
  The cache key is now `ws:token:` + SHA-256(`wsURI`, trailing `/` ignored) + `:` + token, `wsURI` is required (`400` if blank), and `Authenticator.oneTimeTokenVerifyAndDestroy` takes the
  registered `wsURI` as the first argument (`WebSocketAuthHandlerOtt` passes the matched endpoint). Custom `Authenticator` implementations must adopt the new signature; tokens issued before the
  upgrade expire by themselves.

### REF283-19

Security review v4 fixes (security review v4 finding numbers: 19.1 = #1, 19.2 = #4, 19.3 = #5, 19.4 = #6, 19.5 = #7).

- REF283-19.1 `NioConfig` never sent the `nio.server.DefaultResponseHttpHeaders.<name>` headers under their own name: the name was taken as the third dot-separated part of the key, which is always
  `DefaultResponseHttpHeaders` (the prefix has two dots), so CSP, HSTS, X-Frame-Options, X-Content-Type-Options and the CORS headers were never sent (the prefix changed from `server.` to
  `nio.server.`, the index did not).
  The name is now everything after the prefix (`NioConfig.parseDefaultResponseHeaders`), a blank name or value is skipped. Behavior change: the headers that are already in your cfg file are sent now,
  review them before the upgrade (e.g. a `Content-Security-Policy` or `Access-Control-Allow-Origin` copied from the template example takes effect).
- REF283-19.2 BREAKING: the SMTP session was built from the cfg file as it is, so a server without STARTTLS received the SMTP AUTH credentials and the alerts in clear text (STARTTLS was off, and when
  on it was
  optional and could be stripped), and the certificate of any host was accepted (`mail.smtp.ssl.checkserveridentity` is `false` in JavaMail). A missing or blank key now gets the secure value
  (`SmtpClientConfig.applySecureDefaults`): `mail.smtp.starttls.enable=true`, `mail.smtp.starttls.required=true` (not when `mail.smtp.ssl.enable=true`) and `mail.smtp.ssl.checkserveridentity=true`.
  A server without STARTTLS (a plain relay) fails to send until TLS is enabled on it or `mail.smtp.starttls.enable=false` is set explicitly. A security warning is logged at startup for an explicit
  `starttls.enable=false`, `starttls.required=false`, `ssl.checkserveridentity=false` and for `ssl.trust=*`. New documented keys: `mail.smtp.starttls.required`, `mail.smtp.ssl.enable`,
  `mail.smtp.ssl.checkserveridentity`.
- REF283-19.3 BREAKING: `SecurityUtil.whitelistbalcklistilter` (the caller address, request `Method+Path` and JWT claim filters of NioServer, gRPC and `jwt.filter.*`) found a whitelist regex anywhere
  in the target, so the
  entry `10.0.0.5` also accepted `110.0.0.5` and `10.0.0.57`, `/service1/action1/` accepted `GET/admin/service1/action1/x` and `acme` accepted `evilacme`. A whitelist entry now has to equal the target
  or match
  all of it (new `SecurityUtil.matchesEntirely`), a prefix needs an explicit `.*` (`192\\.168\\.1\\..*`, `GET/service1/.*`). Review your whitelist entries before the upgrade, an entry that does not
  match any more
  blocks the request (fail closed). The blacklist still finds an entry anywhere in the target (a partial match can only block more). A target that matched a whitelist regex also skipped the blacklist,
  now the
  blacklist is always applied. The default of `nio.server.filter.CallerAddress.option` and `gRpc.server.CallerAddressFilter.option` is `HostAddress` (the plain IP, `10.0.0.5`) instead of `String`
  (`/10.0.0.5:54321`);
  an existing cfg file keeps the `String` it contains, then the whitelist entries must match `/ip:port` as a whole.
- REF283-19.4 `UrlSanitizer`: a path that decodes to a control character (`%0d%0a`, NUL, ESC, DEL, NEL, U+2028, U+2029, ...) is rejected with `400`. The decoded path is written to the access log
  (`URLSanitized` and
  `URLQueryPath` memos), so `GET /a%0d%0a2026-...%20INFO%20...` could forge a log line (CWE-117). `%enc{%m}{CRLF}` was not added to the Log4j2 template: the access log is multi-line by design.
- REF283-19.5 `GrpcServerInterceptor`: the status descriptions sent to the client no longer contain internal data. The blocked caller IP says `Blocked caller IP` (it contained the matching blacklist
  regex), the
  unexpected authentication failure says `Authentication failed` (it contained the exception message), and the paused and health-check-failed statuses use the fixed text of the HTTP response (they
  contained the
  `User` JSON of the admin who paused the service, and the names of the failed health checks). The details are logged: warn for the blocked IP and the authentication failure, debug for the other two.
- REF283-19.6 (finding #3 of the review): the first start generates the cfg files with `nio.server.ssl.KeyStore=keystore.p12`, `jwt.asymmetric.SigningKeyFile=jwt_private.key` and so on, and copied the
  sample
  key stores, trust stores and JWT keys of the template folder (password `changeit`) next to them. Those private keys were published with jExpress, so a service that kept using them could be
  impersonated (TLS) or have its JWTs
  forged by anyone. The key files are no longer part of the template folder. New class `TemplateKeys` generates them with a new key pair when `ApplicationUtil.createIfNotExist` needs one, so every
  deployment has its own private key.
  Aliases and the password `changeit` are unchanged, the generated cfg files work as before:
  `keystore.p12` (server1/2/3 x 2048/4096, `server{n}_{bits}.jexpress.org`, self-signed RSA, every certificate has the SAN DNS `localhost` and IP `127.0.0.1`),
  `truststore.p12` / `truststore_empty.p12` (the certificates of the `keystore.p12` in the same folder, all / server1 only, whatever the file name is, e.g. `truststore_httpclient.p12`),
  `jwt_private.key` / `jwt_public.key` (RSA 4096, created as a pair, one is derived from the other if only one is missing),
  and the four `*_ml-kem-1024` files (ML-KEM-1024 key issued by a new ML-DSA-87 CA, consistent with each other). An existing file is never replaced; the files are restricted to the owner where the
  file system supports it.
  Also fixed: `GrpcServerConfig` copied the trust store template to `keystore.p12`, it creates the key store now.
  The `SampleKeys` check and the `security.allowSampleKeys` switch of the first version of this item are removed, they are not needed any more. A deployment that still has the old sample files in its
  config folder
  is not detected, replace them by deleting `keystore*.p12`, `truststore*.p12`, `jwt_*.key` and restarting (the cfg files then need the new keys, so also re-import the public keys of your peers if
  any).

### REF283-V5

Security review v5 fixes (`SECURITY-REVIEW.md`). The tag is the number of the finding of the review: `REF283-D7` is finding D7, `REF283-V5-01` is finding V5-01, `REF283-V5-D1` is finding D1. Still
open in the review (not fixed here):
M1, M2, Redis, gRPC, D3, v4#2, D4, D5 and the informational items.

- REF283-D7 BREAKING: `UrlSanitizer` HTML-encoded the query string while it was still percent-encoded. That blocked nothing (`%3Cscript%3E` passed and was decoded afterwards by `QueryStringDecoder`)
  and changed valid values (a raw `'` became `&#39;`, whose `&` split the parameter). The query string is now passed on unchanged: a value read from it is plain data, encode it where you write it into
  HTML (e.g. `org.owasp.encoder.Encode.forHtml`). A malformed escape (`%zz`) is still rejected with `400` by the `QueryStringDecoder` of `NioServerHttpRequestHandler`. The path rules (decoded once,
  REF283-18.4, control characters, REF283-19.4) and `UrlSanitizer.cleanUrlAggressive` are not changed.
- REF283-V5-01 `NioHttpUtil.sendWebResource` cached the `File` of every requested path for `default.web.resource.ttl.sec` (also a path that does not exist), and `SimpleLocalCacheImpl.get` scanned the
  whole map on every call,
  so anonymous requests with many different paths used up the memory and the CPU. Now only an existing file is cached, and the cache is limited by the new `BackOffice` key
  `default.web.resource.cache.maxEntries`
  (default `10000`, `0` = unlimited): when it is full a new file is served without being cached, nothing is evicted. `SimpleLocalCacheImpl` removes the expired entries by a full scan at most once per
  second,
  the entry that is read is checked on its own, so `get` and `getWithEvicted` return what they returned before. New constructor `SimpleLocalCacheImpl(int maxEntries)`; the default constructor is
  unlimited as before (the logout blacklist and the one-time tokens must not be dropped).
- REF283-V5-02 BREAKING for callers without a numeric id: `User.equals/hashCode/compareTo` compared only `tenantId` and `id`, so all the callers of the external issuers (tenantId 0, id 0) and all the
  users of the LDAP login (`new User(0L, uid)`) were equal, and the same `sub` of two issuers was one caller (an application that keys data by the caller mixed them up). A caller with id 0 is now
  identified by issuer + uid as well.
  New `Caller.getIssuer()` (default method, `null`) and `User.issuer`: `BootAuthenticator.fromJwt` sets it to the `iss` of a token of another issuer, own tokens and the LDAP login have none.
  It is part of the JSON of the one-time token (a node of an older version cannot read it, a one-time token lives 10 seconds). A caller with a numeric id is compared as before.
- REF283-V5-03 `BootAuthenticator.signJWT(username, pwd, ...)` (the login of `BootController`) had no limit, so a password could be guessed online without end, and the directory answered an unknown
  user name faster than a wrong password.
  New `LoginThrottle`: the failed logins are counted per user name + address and per address (the TCP peer) within a window. A counter that reaches its limit locks its key, the lock doubles for every
  following lock
  up to a maximum, and a locked login is answered with `429 Too Many Requests` and `Retry-After` without asking the directory (also for the right password, and the same for an unknown user name).
  A successful login clears the counter of the user name + address. A failed login is answered after at least `login.failure.minDuration.milliseconds`, so its duration does not tell a wrong password
  from an unknown user name.
  New `AuthConfig` keys (section 1.4): `login.throttle.maxFailures.perUser` (`5`), `login.throttle.maxFailures.perAddress` (`100`), `login.throttle.window.seconds` (`300`),
  `login.throttle.lock.seconds` (`60`),
  `login.throttle.lock.max.seconds` (`900`), `login.failure.minDuration.milliseconds` (`300`); `0` turns a limit off (a warning is logged at startup when both limits are `0`). The counters are in the
  memory of the node,
  override `BootAuthenticator.loginThrottle()` to share them. Behind a reverse proxy the address is the one of the proxy (`X-Forwarded-For` is never trusted): raise the per-address limit or set it to
  `0` there.
  `BootController.login` keeps the `429` (it set `401` for every login without a token). The group lookup of `LdapAgent.authenticateUser` stays before the bind on purpose (the connection is bound as
  the user after it).
- REF283-V5-04 `LdapAgent.generateSSHA` (used by `createUser` and `changePassword`) wrote a single round of the digest with a 4 byte salt, and labelled every algorithm `{SSHA}`, so a directory server
  read a SHA-256 or SHA3-256 value as SHA-1
  and could not verify it. Now the value is labelled with its real scheme and the default is `PBKDF2-SHA256`: `{PBKDF2-SHA256}iterationssalthash` (600000 iterations, 16 byte salt; the format of the
  OpenLDAP `pw-pbkdf2` module,
  `PBKDF2-SHA512` has 210000), the salted SHA-2 schemes are `SSHA512`, `SSHA384` and `SSHA256` (also `SHA-512`, `SHA-384`, `SHA-256`), all with a 16 byte salt. The directory server has to support the
  scheme you choose (389-DS and OpenDJ support the SSHA2 ones, OpenLDAP needs `pw-pbkdf2` or `pw-sha2`). `SSHA` (SHA-1), `SMD5` (MD5) and any other JDK digest (`SHA3-256` was the default, it is
  written as `{SSHA}` as before) still work and log a warning.
  The default is `PBKDF2-SHA256` now (a cfg file that has `ldap.PasswordAlgorithm=SHA3-256` keeps it, and gets a warning at startup), and the algorithm is a setting of the `LdapAgent` instance (new
  constructor
  `LdapAgent(cfg, baseDN, isAD, tenantGroupName, passwordAlgorithm)`, `getPasswordAlgorithm()`) instead of the static `LdapAgent.PASSWORD_ALGORITHM`, which was shared by all the instances and ignored
  `ldap.PasswordAlgorithm`.
  The constructor without it, a blank value and a blank `algorithm` of `createUser/changePassword` use `AuthConfig.DEFAULT_LDAP_PASSWORD_ALGORITHM`, the new `boot.conf` key `algorithm.PasswordDigest`
  (section 5.2, default `PBKDF2-SHA256`,
  read once at startup); `LdapAgent.build()` passes `ldap.PasswordAlgorithm`, which is blank by default now (= the `boot.conf` value). New
  `LdapAgent.generatePasswordHash(password, algorithm, pbkdf2Iterations)`; an empty password is rejected;
  `hashMD5Password` (unsalted) is deprecated. The hashes that are already in the directory are not changed.
- REF283-V5-07 `nio.server.WebSocket.Compress.maxAllocation=0` means unlimited in Netty, so a compressed frame (up to `nio.server.WebSocket.maxFrameSize`, 5MB) could be inflated to gigabytes by a
  client that has a one-time token.
  `0` (the default, and the value of the existing cfg files) now means the same size as `nio.server.WebSocket.maxFrameSize`, `NioConfig.getMaxCompressAllocation()` never returns an unlimited value,
  and a frame that
  inflates beyond it closes the connection. Set a larger value if your frames inflate more than that.
- REF283-V5-08 (a) no connection was closed when it was idle or stalled (`nio.server.ReaderIdleSeconds` and `WriterIdleSeconds` are `0`). New `nio.server.HttpIdleTimeoutSeconds` (default `60`, `0` =
  never): `HttpIdleStateHandler` closes an HTTP connection that
  has had no read, no write and no request in progress for that time, so an idle keep-alive connection, a client that sends nothing and a client that stops reading the response are closed, while a
  request that is being processed (it can take longer) and a response that is being sent keep the connection open. WebSocket connections are not affected. `ReaderIdleSeconds` and `WriterIdleSeconds`
  are unchanged (default `0`): they are the heartbeat of non-HTTP socket clients,
  the reader idle closes a connection that did not receive a byte even if its request is still being processed, and the writer idle writes the raw text `ping`, neither is right as an HTTP default. (b)
  `nio.server.BizExecutor.QueueSize` was `Integer.MAX_VALUE`, an overload piled up the requests and their bodies in memory; the default is `1000`, a request that does not fit in is answered with
  `429 Too Many Requests`.
  It is not used with `nio.server.BizExecutor.mode=VirtualThread` (default). A cfg file that was generated by an earlier version has `QueueSize=2147483647` and keeps it (a warning is logged for the
  other modes), set `1000` there.
- REF283-V5-09 `BootHttpFileUploadHandler` sent a response for every completed file part (several responses for one request, which a client on a keep-alive connection pairs with its next requests),
  and none when the request had no file (the client waited for its timeout); an `IOException` while reading the file or serializing the result was swallowed too. BREAKING for an application that
  uploads several files in one request: every multipart request gets exactly one response now.
  `onFileUploaded` is called once, for the only file, when the whole request is received (so `params` also has the attributes that come after the file part). A request with more than one file part is
  answered with `400` without calling it,
  a request without a file with `400` (`NIO_FILE_UPLOAD_BAD_REQUEST`), and an `IOException` with `500`; send several files in separate requests. `MultipartUtil.isMultipart` compared the media type
  case-sensitively, so `Multipart/Form-Data` was
  not taken as an upload (it passed to the next handler as a normal request, and `BootHttpFileUploadRejector` did not reject it). It is case-insensitive now, and the new
  `MultipartUtil.normalizeMediaType` writes the media type in lower case
  before the `HttpPostRequestDecoder` of Netty (which compares it case-sensitively as well) reads the request.
- REF283-V5-D1 BREAKING: `JaxRsRequestProcessor` read the method-level `@PermitAll`, `@DenyAll` and `@RolesAllowed` but, at the class level, only `@RolesAllowed`, so a `@DenyAll` or `@PermitAll` on a
  controller class was ignored and every method without its own
  annotation was public (no token needed). Now `@RolesAllowed`, `@PermitAll`, `@DenyAll` and the new `org.summerboot.jexpress.annotation.rest.Anonymous` (public on purpose) all work on the method and
  on the class: the annotation of the method wins over the annotation
  of the class, and only one of the four is allowed on the same method or class (the class level was not checked before), otherwise the application does not start. A class-level `@PermitAll` means the
  same as on a method (a logged-in caller who has any declared role),
  a class-level `@DenyAll` answers 401 without a valid token and 403 with one. The class-level annotation is looked up on the controller class and then on its superclasses (the nearest wins): these
  annotations are not `@Inherited`, so the annotation of a base controller,
  and of a controller that Guice enhanced with an interceptor, was ignored too. New boot.conf key `security.defaultDeny` (section 5.8, default `false`, read at startup): `true` denies a method that
  has none of the four, like `@DenyAll`. The login, logout and one-time token
  methods of `BootController` are marked `@Anonymous`, so they stay reachable with `security.defaultDeny=true` (an application that overrides them has to mark the override); `loadtest/{delayMilsec}`
  (M1) is not changed here. At startup the methods without any of the four
  are listed in a warning (they are public, or denied with `security.defaultDeny=true`) and counted in the startup memo. Upgrade: a controller class that has `@PermitAll` now needs a token and one
  that has `@DenyAll` is locked (both were public), the class-level `@RolesAllowed`
  of a base controller now also applies to its subclasses, a method without any annotation is public as before. `JaxRsRequestProcessor` has a constructor with the `defaultDeny` flag (the old one reads
  `security.defaultDeny`) and `getAccess()`.

### 🐛 REF283-20: `NoClassDefFoundError: net/bytebuddy/NamingStrategySuffixingBaseNameResolver` at startup (JPA) when another library brings an older ByteBuddy

- Symptom (also on JDK 25.0.5): the application stops in `JpaHibernateConfig.buildEntityManagerFactory()` with `java.lang.NoClassDefFoundError: net/bytebuddy/NamingStrategySuffixingBaseNameResolver`
  (stack: `ServiceLoader` -> `BytecodeProviderInitiator.initiateService`), right after the `rootPackageNameList` debug line of the entity scan.
- Cause: not the JDK. The ByteBuddy bytecode provider of Hibernate 7 needs ByteBuddy >= 1.12.8 (`hibernate-core 7.4.18.Final` is built with 1.18.14), but jExpress did not manage ByteBuddy, so Maven
  picked the nearest one: `byte-buddy 1.10.14` of a **test-scoped** library (`powermock-core 2.0.9`, 3 levels deep, Hibernate's is 4+ levels deep). Because Hibernate needs ByteBuddy at runtime,
  Maven also widened the scope of that winner from `test` to `runtime`, so the old jar was copied to `run/lib` and used at runtime. Any other library with an older ByteBuddy (Mockito 3.x/4.x, the
  Spring Boot 2.x BOM, ...) does the same.
- Fix (see [CONTRIBUTING.md](../CONTRIBUTING.md) section 2): `jexpress-dependencies` locks `net.bytebuddy:byte-buddy` and `byte-buddy-agent` to the new property `byte-buddy.version` (`1.18.17`, the
  ByteBuddy of `mockito-core 5.25.0`, patch level above Hibernate's), which applies to every application that inherits `jexpress-starter-parent` or imports the BOM, whatever the dependency depth.
  `jexpress-starter` and the legacy `jexpress` also declare `byte-buddy` (`runtime`) as a direct dependency, so an application that uses neither the parent nor the BOM gets it too (nearest wins).
- Upgrade: rebuild the application with `mvn clean package` (a stale `run/lib/byte-buddy-*.jar` is not removed by `package` alone) and check `mvn dependency:tree -Dverbose -Dincludes=net.bytebuddy`:
  only `byte-buddy:1.18.x:runtime` may be used. An application that sets its own ByteBuddy version (its own `<dependencyManagement>` ahead of the BOM, or a direct dependency) must keep it >= 1.17.7
  (JDK 25) and >= `byte-buddy.version`.

### 🐛 REF283-21: SMTP: a mail server that does not answer blocks the sender, and the failure log does not say which server it is about

- Symptom: `FATAL BootPostOfficeImpl Failed to send email: java.net.ConnectException: Connection timed out: getsockopt`. `Connection timed out` means the server did not answer the connection at all,
  so it is
  the network: a wrong `mail.smtp.host` / `mail.smtp.port`, a firewall that drops the outbound port, or a relay that does not allow the application server (`Connection refused` would mean that nothing
  listens on the port). Only the root cause was logged, so the host and port that JavaMail puts in the exception around it (`Couldn't connect to host, port: <host>, <port>; timeout -1`) were lost,
  and a TLS or authentication failure never had them.
- Cause: no SMTP timeout was set, and JavaMail waits for ever without one (the connection: until the OS gives up). A server that accepts the connection and then does not answer blocked the caller of
  `sendAlertSync`, `sendEmailSync` and `ping`, or a `BackOffice` thread for `sendAlertAsync` and `sendEmailAsync`.
- Fix: `BootPostOfficeImpl` logs `Failed to send email via <host>:<port>: <root cause>` (new overridable `sendFailureMessage`, `SmtpClientConfig.getSmtpServer()`: the port as JavaMail resolves it, 25
  or
  465 with `mail.smtp.ssl.enable=true`). New documented keys `mail.smtp.connectiontimeout` (default `10000` ms), `mail.smtp.timeout` (`60000`, the wait for the answer of the server) and
  `mail.smtp.writetimeout` (`60000`, JavaMail needs one extra thread per connection for it): a missing or blank key gets the default (`SmtpClientConfig.applyTimeoutDefaults`), an explicit value is
  kept,
  `0` is no limit as before. A value that is not a number fails the startup (JavaMail ignored it and waited for ever).
- Upgrade: a connection that is not answered within 10 s now fails with `SocketTimeoutException: Connect timed out`, and a mail server that needs more than 60 s to answer a command is cut off: raise
  the keys in
  `cfg_smtp.properties`, or set `0`. To check the connection from the application server see [GUIDE_v1.md](GUIDE_v1.md) section 7.4.

### ✨ `EncryptionUtil`: encrypt and decrypt a file with a password

- New `EncryptionUtil.encrypt(password, plainDataFileName, encryptedFileName)` and `decrypt(password, encryptedFileName, plainDataFileName)` (`char[]` or `String` password).
  PBKDF2 (`algorithm.SecretKey`, `count.algorithm.SecretKey.iteration`, ...) derives an AES-256 key from the password and a random salt, AES-256-GCM encrypts the file as a stream.
  The file is `salt | iv | ciphertext + GCM tag`, the same package as `encrypt(char[], byte[])`, so the password is all that is needed to decrypt it.
  The output is written to a temp file next to the target and moved over it only after success (`decrypt`: after the GCM tag is verified), so a wrong password, a modified file or an I/O error
  leaves no partial output, an existing target stays intact, and encrypting a file onto itself is safe. An empty password is rejected.
  To check the original against the restored file, compare `EncryptionUtil.md5(File)` (`algorithm.MessageDigest`, `SHA3-256` by default).
  The JDK releases GCM plaintext only after it has read the whole ciphertext, so `decrypt` holds the file in memory.

### ♻️ ADR-0001: Architecture & Dependency Governance

- 💡 **Overview of Directory Structure**

 ```text
 jexpress-build/                   <-- Root build aggregator POM (packaging: pom)
 ├── jexpress-dependencies/        <-- Module 1: Bill of Materials (BOM) for dependency management (packaging: pom)
 ├── jexpress-starter-parent/      <-- Module 2: Parent POM for downstream applications (packaging: pom)
 ├── jexpress-core/                <-- Module 3: Pure core implementation with clean dependencies (packaging: jar)
 ├── jexpress-pdf/                 <-- Module 4: Optional PDF & FreeMarker support (iText, openhtmltopdf, PDFBox, Batik overrides)
 ├── jexpress-starter/             <-- Module 5: Standard OOTB starter (core + enforced security overrides, no PDF)
 └── jexpress/                     <-- Module 6: [Backward-Compatible Facade] jexpress-starter + jexpress-pdf
 ```

- 📦 **PDF & FreeMarker moved to the new optional module `jexpress-pdf`**
    - Moved from `jexpress-core`: `org.summerboot.jexpress.integration.pdf.*`, `org.summerboot.jexpress.integration.template.freemarker.FreeMarker`, and
      `org.summerboot.jexpress.util.format.PageCssUtil`. Package names are unchanged, so no `import` changes are needed.
    - Moved dependencies: `freemarker`, `jsoup`, `iText` (`provided`), `html2pdf` (`provided`), `openhtmltopdf`, `PDFBox`, `xmpbox`, and the Batik/xmlgraphics overrides.
    - `jexpress-core` and `jexpress-starter` no longer bring any PDF/FreeMarker dependencies, so no `<exclusions>` are needed. Applications that use them add:


       ```xml
       <dependency>
          <groupId>org.summerboot</groupId>
          <artifactId>jexpress-pdf</artifactId>
       </dependency>
       ```


    - The legacy `jexpress` artifact keeps them out of the box (depends on `jexpress-starter` + `jexpress-pdf`). To drop PDF, switch to `jexpress-starter`.

---

- 🔧 **Migration Guide**
    - **Option 1 (Recommended)**: Inherit directly from `jexpress-starter-parent` for out-of-the-box compiler baselines and dependency management:


       ```xml
       <parent>
          <groupId>org.summerboot</groupId>
          <artifactId>jexpress-starter-parent</artifactId>
          <version>2.8.3</version>
          <relativePath/>
       </parent>
  
  
       <dependencies>
          <dependency>
              <groupId>org.summerboot</groupId>
              <artifactId>jexpress-starter</artifactId>
          </dependency>
  
  
          <!-- Optional: add PDF/FreeMarker support -->
          <dependency>
              <groupId>org.summerboot</groupId>
              <artifactId>jexpress-pdf</artifactId>
          </dependency>
       </dependencies>
       ```


    - **Option 2 (Custom Corporate Parent POM)**: If your business application must inherit from a unified internal parent project and cannot modify `<parent>`, import the
      `jexpress-dependencies` BOM:


       ```xml
       <dependencyManagement>
          <dependencies>
              <dependency>
                  <groupId>org.summerboot</groupId>
                  <artifactId>jexpress-dependencies</artifactId>
                  <version>2.8.3</version>
                  <type>pom</type>
                  <scope>import</scope>
              </dependency>
          </dependencies>
       </dependencyManagement>
  
  
       <dependencies>
          <dependency>
              <groupId>org.summerboot</groupId>
              <artifactId>jexpress-starter</artifactId>
          </dependency>
       </dependencies>
       ```


    - **Option 3 (Seamless `<= 2.8.2` Backward Compatibility)**: Existing applications can upgrade to `2.8.3` without changing coordinates:


       ```xml
       <dependency>
          <groupId>org.summerboot</groupId>
          <artifactId>jexpress</artifactId>
          <version>2.8.3</version>
       </dependency>
       ```


    - **Option 4 (Shared Library / SDK Development)**: When developing a shared library or SDK (`library-a`) that compiles against jExpress APIs without leaking transitive
      dependencies to downstream
      applications, import the `jexpress-dependencies` BOM and declare `jexpress-core` with `<scope>provided</scope>` (downstream business applications consuming this library
      should supply the runtime
      via **Option 1** or **Option 2**):


       ```xml
       <dependencyManagement>
          <dependencies>
              <dependency>
                  <groupId>org.summerboot</groupId>
                  <artifactId>jexpress-dependencies</artifactId>
                  <version>2.8.3</version>
                  <type>pom</type>
                  <scope>import</scope>
              </dependency>
          </dependencies>
       </dependencyManagement>
  
  
       <dependencies>
          <dependency>
              <groupId>org.summerboot</groupId>
              <artifactId>jexpress-core</artifactId>
              <scope>provided</scope>
          </dependency>
       </dependencies>
       ```

---

## Version 2.8.2 (2026-11-28)

- ♻️ Dependency Management
- 🔒 Fixed vulnerabilities from dependencies:
    - [CVE-2022-34169](https://mvnrepository.com/vulnerabilities/CVE-2022-34169)


- REF282-1: Properly handle null inputs in HealthMonitor.inspect(null) and BootAuthenticator.getBearerToken(HttpHeaders)

## Version 2.8.1 (2026-11-24)

- 🔒 Fixed vulnerabilities from dependencies:
    - [CVE-2026-102554](https://mvnrepository.com/vulnerabilities/CVE-2026-102554)
- 🔧 Migration guide: configuration updated, to migrate: use `java -jar <yourapp>.jar -format [-domain <domainname>]`
- 💥 log4j2.xml updated
- 💥 GrpcServerConfig.overrideDefaultConfig now reads new config section **`4. gRpc.server ServerBuilder Settings`** to allow user override default value of Enforcement Policy,
  Server Keepalive,
  Connection Management and Size Protection.
- gRPC server detect ping: override GrpcServerInterceptor.isPing(methodName)
- gRPC server sanitize user input and logging: override `GrpcServerInterceptor.buildListener(...)`, and override `GrpcServerCallListener.sanitizeUserInput(originalInput)` and
  `buildClientServerCommunication(...)`
- Default line break (etc/boot.conf default.lineSeparator=LF): default to LF (Unix/Linux) (was system) for all generated files, including log files, config files, and generated PDF
  files. This change
  ensures consistent line endings across different operating systems and prevents potential issues when transferring files between Windows and Unix/Linux environments.
- 💥 HttpRpcClient: added index# in the log for each concurrent request to help identify and trace individual requests in high-concurrency scenarios.
    - RpcDelegate renamed to RpcClient
    - RpcDelegateHttpClientImpl renamed to HttpRpcClient
    - HttpRpcClient.getHttpClientConfig() renamed to getConfig() to provide access to the underlying HttpClientConfig for advanced configuration and customization.
    - HttpClientConfig: refactoring to support new configuration (**`HttpClient.request.limiter.max.concurrent`** and **`HttpClient.request.limiter.queuing.timeout.ms`**) items for
      limiting concurrent
      requests
      in
      high-concurrency scenarios.
    - HttpClientConfig: refactoring to support new configuration (**`networkaddress.cache.ttl`** and **`networkaddress.cache.negative.ttl`**) items for controlling DNS cache
      behavior, allowing
      fine-tuning of DNS resolution and caching strategies.
    - HttpClientConfig: refactoring to support new configuration (**`jdk.httpclient.keepalive.timeout`** and **`jdk.httpclient.keepalive.timeout.h2`**) items for controlling the
      lifetime of idle
      connections in the HTTP/1.1 and HTTP/2 connection pools, improving resource management and connection reuse.
    - RpcDelegate.rpcEx(): refactoring to support exception logging, exception details and exception cause in the context memo log, and to support exception cause in the
      ServiceError response.
    - RpcResult: refactoring to handle streaming response auto-close and auto-cleanup, preventing resource leaks and ensuring proper cleanup of resources after processing streaming
      responses.
    - At the moment an exception occurs, capture the full list of candidate IP addresses resolved for the current domain name.
    - support request type: String, InputStream, Stream, byte[], Path, Flow.Publisher and custom
    - HttpClientConfig: new config items for idle event - **`HttpClient.request.idleEventMonitor.threshold.second`** and **`HttpClient.request.idleEventMonitor.name`**
    - implements IdleEventMonitor.IdleEventListener
- etc/boot.conf: new config item **`jwt.verify-on-receipt`**: Determines whether the server verifies the JWT immediately upon receipt, even if it is not used in subsequent
  processing. Defaults to true
  to adhere to fail-fast and defense-in-depth principles, and should only be set to false when running a mock server. This item was hardcoded as true.
- IdleEventMonitor:
    - Refactored for nanosecond-precision control and idempotent startup
    - added report(..) feature
    - `AppLifecycleHandler` implements `IdleEventMonitor.IdleEventListener` on behalf of `NioServer` and `GrpcServer`; `NioServer` and `GrpcServer` automatically invoke
      `resetIdleTimer()` after
      receiving an HTTP or gRPC request.
    - `HttpRpcClient` implements `IdleEventMonitor.IdleEventListener` and automatically invokes `resetIdleTimer()` after sending a request.
    - `GrpcClient` implements `IdleEventMonitor.IdleEventListener`; and automatically invokes `resetIdleTimer()` after sending a request.
- REF280-1: gRPC server reference number format changed to `xxxxxx-g{x}` (previously shared the same `xxxxxx-{x}` format as the NIO HTTP server) so that gRPC and HTTP requests can
  be easily
  distinguished when a single server runs both gRPC and HTTP services concurrently.

## Version 2.7.5 (2026-11-01)

- ServiceError.ref is now sanitized to null if it is blank or empty, preventing the inclusion of empty or whitespace-only strings in error responses. This change enhances the
  clarity and consistency
  of error reporting by ensuring that only meaningful references are included in the ServiceError object.
- REF275-1: Enforce JJWT to use Jackson 3
- RpcDelegate and RpcResult: refactoring
- PdfBuilder: extra space for single page PDF
    - removed **`PostOffice`** parameter, replaced with **`SinglePageHeightCalculationListener.onHeightCalculationRetry()`** to let caller decide what to do when retry happened.
        - Multiple **`SinglePageHeightCalculationListener`** can be added via **`PdfBuilder.addListener()`**
        - Multiple **`SinglePageHeightCalculationListener`** can be removed via **`PdfBuilder.removeListener()`**
        - A one time **`SinglePageHeightCalculationListener`** can be provided via **`htmlToPdf(...)`** to override added listeners
    - max retry can be defined by caller via **`PdfBuilderConfig.setSinglePageHeightCalculationMaxIteration(int)`**, the default value is 3; it was previously hardcoded to 2.

## Version 2.7.4 (2026-10-24)

- 🔒 Security patch: Jackson Databind
- 💥 Http Client upgrade:
    - HttpClientConfig: refactor with new configuration items.
    - RpcDelegate and RpcResult: Support streaming processing of large HTTP client response bodies in high-concurrency scenarios.
- 💥 Refactoring: @GrpcController renamed to @GrpcService, roll back and revert changes from v2.7.1
- ✨ Updated feature: when **`SessionContext.status(HttpResponseStatus.OK)`** is called, it will not auto convert to 204 (No Content) even if the response body is empty
- ✨ Updated feature: admin URL **'/checkhealth'** now returns detailed health check results in JSON format, including the list of failed health checks if any.
- ✨ Updated feature: etc/boot.conf: new configuration item: naming.logging.protectedContentReplaceWith= ***, to replace sensitive content in logs with asterisks (***)
- ✨ Updated feature: cfg_nio.properties: `ping.sync.HealthStatus.emptyHealthCheckPolicy` and `ping.sync.HealthStatus.requiredHealthChecks` have been deprecated, use
  `nio.server.defaultRequiredHealthChecks` instead
- ✨ Updated feature: cfg_grpc.properties: `gRpc.server.HealthStatus.emptyHealthCheckPolicy` has been deprecated, use `gRpc.server.defaultRequiredHealthChecks` instead
- ✨ Updated feature: gRPC server now supports health check for each gRPC method via `@RequiresHealthCheck` annotation.
    - for any gRPC BindableService method with **`@RequiresHealthCheck`** annotation: if the required health checks fail, the request is rejected and a 9 FAILED_PRECONDITION error
      is returned.
    - for any gRPC BindableService method without **`@RequiresHealthCheck`** annotation: it depends on the new gRPC server configuration in cfg_grpc.properties: item
      `gRpc.server.HealthStatus.requiredHealthChecks`
- 🔧 Migration guide: use CLI **'-format'** to format etc/boot.conf, cfg_grpc.properties and cfg_nio.properties to see the new configuration items
- New feature: **`JnaUtil.loadLibrary()`** - loads a Linux shared library from a byte array using a memory-backed file.

> ### 📌 REF274-1: Gateway Security & Compatibility Guidelines for RSA Encryption
>
> * Affected configuration: `transformation.Asymmetric` inside `etc/boot.conf` (section 5.3)
> * **STRONGLY RECOMMENDED:** Prioritize the short transformation string **`"RSA/ECB/OAEPPadding"`**. The SDK automatically reinforces this mode with the highest security
>   specification (**Dual
>   SHA-256**) and ensures perfect cross-platform compatibility for decryption in multi-language backends such as **Go, Python, and C#**.
> * **NOT RECOMMENDED:** Avoid using long transformation strings that explicitly contain `WITH` (e.g., *`"RSA/None/OAEPWithSHA-256AndMGF1Padding"`*). This triggers Java's legacy
>   underlying behavior,
>   which silently falls back to the outdated **SHA-1** for the internal MGF1 hash.

## Version 2.7.3 (2026-09-09)

- Security patch
- REF273-1: BootHttpRequestHandler.handleRequest () remove the previously appended tenant and user ID from the thread name to avoid potential information leakage in logs or thread
  dumps. The thread
  name is now restored to its original state after processing the request.

## Version 2.7.2 (2026-08-15)

- Security patch: CVE-2026-59889 CVE-2026-54515 caused by Jackson Databind 2.22.0
- Security patch: CVE-2026-59889 caused by Jackson Databind 3.2.0
- Security patch: CVE-2026-71497 caused by Jsoup 1.22.2
- cache ping ttl and verify time are now configurable via boot.ini: cache.ping.ttl.milliseconds and cache.ping.verify.milliseconds

## Version 2.7.1 (2026-06-28)

- 🔒 Security Patch: jjwt-jackson's dependency has 5 security issues caused by old Jackson2 lib
- 🛠 REF2610-1: support application without package specified
- Refactoring: BootConstant -> BootConstants
- Refactoring: RPC*.java -> Rpc*.java
- Refactoring: @Inspector renamed to @HealthCheck
- Refactoring: HealthInspector.java renamed to HealthChecker.java
- Refactoring: @GrpcService renamed to @GrpcController
- Refactoring: @ImportResource renamed to @ConfigFilename
- Refactoring: ApplicationUtil.runAndWaitForAllResults () renamed to ConcurrentUtil.runAndWaitForAllResults ()
- Refactoring: predefined URI constants inside BootURI
- Refactoring: SessionContext.forcePrettyResponse (boolean) -> SessionContext.pretty (Boolean), it will override @Log (pretty = ?)
- Refactoring: Architecture-Oriented package names are re-organized, migration guide via IntelliJ > Editor > General > Auto Import, check the following two options, then delete the
  broken imports:
    - Add unambiguous imports on the fly
    - Optimize imports on the fly
- ✨ New API: @RequiresHealthCheck for @Controller class/method
- ✨ New API: util.pdf package.PDFBuilder, PDFBuilderConfig and ProtectionSpec
- ✨ New feature: org.summerboot.jexpress.util.io.FileUtil
- ✨ New feature: @Controller now handles Web methods as file downloads if the return type is: java.io.File, java.nio.file.Path, or byte[]
- ✨ New API: FormatterUtil.formatCurrency (BigDecimal amount, RoundingMode roundingMode)
- ✨ New API: LargeFileStreamHandler for streaming large file response with low memory usage, and support for WebSocket for partial content delivery.
- WebResourceController.requestWebResource with @Daemon to serve web resources with enhanced reliability.
- Performance improvement: AgentPdfBox - Serial graphics processing converted to parallel processing
- @Ping will return a new field affectedServices in the response if there are any unhealthy services.
- performance improvement: use LongAdder instead of AtomicLong for GrpcServiceCounter to reduce contention in high concurrency scenarios.

#### Architecture-Oriented packaging layering Rules

```text
┌──────────────────────────────────────────────┐
│                    boot                      │ wires everything (only)
└───────┬──────────────────────┬───────────────┘
       ▼                      ▼
┌────────────────────┐  ┌──────────────────────────┐
│ webserver | infra  │  │        security          │
│                    │  │        boot.lifecycle    │
└────┬────────┬──────┘  └──────────────┬───────────┘
    ▼        ▼                        ▼
┌──────────────────────────────────────────────┐
│               api | annotation               │ models, errors, session
└──────────────────────────────────────────────┘
                   ▲
                   │
┌──────────────────────────────────────────────┐
│                integration                   │ optional adapters
└──────────────────────────────────────────────┘
                   ▲
                   │
┌──────────────────────────────────────────────┐
│                   util                       │ pure helpers, no fw deps
└──────────────────────────────────────────────┘
```

## Version 2.6.9 (2026-04-24)

### 🔒 1. Security Update: Netty HTTP Request Smuggling Vulnerability (GHSA‑pwqr‑wmgm‑9rr8) and Log4J CVE-2026-34480

jExpress 2.6.9 includes two important security upgrades to address a vulnerability disclosed by the Netty and Log4J project.

#### 📌 Impacted Versions

According to the official Netty advisory, the vulnerability affects:

- Netty versions`<= 4.2.9.Final`
- Log4J version`<= 2.25.3`
- jExpress versions`<= 2.6.8.Final`

#### 🛠 Fix Included in This Release

jExpress v2.6.9 has upgraded

- Netty to: 4.2.12.Final
- Log4J to : 2.25.4

This version contains the complete upstream fix for the vulnerability and additional stability improvements.

#### ✔ Is jExpress Affected?

jExpress relies entirely on Netty’s official HTTP decoders and Log4J, and does **not** implement any custom HTTP parsing or logging logic.
Therefore, upgrading Netty to a patched version fully mitigates the vulnerability.

#### 🔧 Recommendation

All users are strongly encouraged to upgrade to **jExpress 2.6.9 or later** to ensure their applications remain secure.

### ✨ 2. Features and Enhancements

- return Application session ID when admin request version
- new Annotation: @ParamCollectionDelimiter - to be used if developer need to override the default delimiter: comma (",")
- Scope: to be used in @Controller class or method level.
- Example: @ParamCollectionDelimiter (";") means your List\<Object\> will use ; as the delimiter (obj1; obj2; obj3; ...)
- @Controller.responseHeader_ServerTs default value, was hardcoded, is now configured in boot.ini (line 138): naming.responseHeader.X-Reference=X-Reference
- @Controller.responseHeader_Reference default value, was hardcoded, is now configured in boot.ini (line 139): naming.responseHeader.X-ServerTs=X-ServerTs
- New API: force pretty response for specified @Controller method via SessionContext.forcePrettyResponse (true)
- File response and redirect response now come with SessionContext response headers
- Ping handler response header now includes X-Reference and X-ServerTs
- New API: ApplicationUtil.runAndWaitForAllResults (List\<Callable\<T\>\> tasks, List\<T\> results): Use multi-virtual-threaded concurrent calls and wait for all calls to complete
  before summarizing
  and returning and The results keep the same order as tasks
- make SessionContext thread safe
- New cfg_nio.properties added: #nio.default.response.Charset=UTF-8: Accept-Charset header is deprecated and no longer used by modern browsers, servers often default to a widely
  compatible encoding (like UTF-8) or the resource's default encoding for better user experience.
- Reformating config files
- New Class: CustomizedJsonField and AdditionalFields, ServiceError and Err now both extend AdditionalFields class, so that adAdditionalField (String key, Object value) can be used
  to set customized
  JSON fields
- RFE269-1: Enhanced Security check - gRPC Client
- REF269-2: Enhanced logging - Separate service logs from status logs by updated log4j2.xml, enabled logging with hitId.
- REF269-3a: Enhanced CLI Security - implemented password masking and removed "-auth"
- REF269-3b: New API SecurityUtil.promptPassword ();
- REF269-4: Enhanced gRPC client config description (GRPCClientConfig.java)
- REF269-5: @Config supports format and example
- REF269-6: HTTP and gRPC request can be filtered by JWT whitelist/blacklist, JWT filter configurations are added into cfg_auth.properties and handled by BootAuthenticator
- REF269-6: default lineSeparator is now configurable in etc/boot.ini (default.lineSeparator=system). Use case: If your Java application is running on Windows but specifically
  generating config files
  intended for a Linux system, you should set default.lineSeparator=Linux
- REF269-7: Enhanced/refactoring cfg_nio.properties: added section "2.2 NIO Security - Filter", filter by caller address and request
- REF269-8: New CLI: -format (format configuration files)
- REF269-9: Error Code Offset - The new `errorCodeBase` in boot.conf defines the starting numeric range for error codes within this framework.
- REF269-10: New API BackoffStrategy

## Version 2.6.8 (2026-03-11)

#### ✨ Features and Enhancements

- Jackson migrated to v3.x: com.fasterxml.jackson -> tools.jackson ([Jackson 3 Migration Guide][4])
- JSON/XML response show empty array by default, and now config line is added to cfg_nio.properties added line136: #nio.JAX-RS.toJson.IgnoreEmptyArray=false

[4]: https://github.com/FasterXML/jackson/blob/main/jackson3/MIGRATING_TO_JACKSON_3.md

## Version 2.6.6 (2026-02-11)

#### ✨ Features and Enhancements

- PDFBox lib migrated to io.github.openhtmltopdf from com.openhtmltopdf by Sam Li 黎韦辰
- Enhanced security for requesting file downloading/content: SecurityUtil.escape4Filename
- Enhanced security: reject and response 400 when URL contains illegal char or Path Traversal

#### 💥 Breaking Changes & API Refactoring

- SessionContext: uri () renamed to uriRawDecoded () - the difference between SessionContext.uriRawDecoded () and ServiceRequest.getHttpRequestPath ():
- SessionContext.uriRawDecoded () is the raw URI from FullHttpRequest.uri ()
- ServiceRequest.getHttpRequestPath () is the URI from QueryStringDecoder.path (uriRawDecoded)

## Version 2.6.5 (2025-12-18)

#### 💥 Breaking Changes & API Refactoring

This release introduces significant simplification and consolidation of the application lifecycle management APIs. Migration is required for projects using the deprecated
interfaces.

- **Lifecycle API Consolidation:**
- **Removed/Deprecated:** The interfaces **`SummerRunner`** has been removed.
- **New Interface:** All (SummerRunner and IdleEventMonitor.IdleEventListener) combined functionality for initialization, startup, and idle event listening is now consolidated into
  the new \* \*
  `AppLifecycleListener`** / **`AppLifecycleHandler`\*\* interface.
- **Startup Method Renamed:**
- The functionality previously found in **`SummerRunner.run()`** has been moved to **`AppLifecycleListener.beforeApplicationStart()`**.

#### ✨ Features and Enhancements

- **Unified Idle Event Handling:**
- The `AppLifecycleHandler` now supports unified handling of idle (inactivity) events for both the NIO HTTP server and the gRPC server.
- **Dynamic Idle Interval:**
- The `IdleEventMonitor` now determines its detection interval via the new API **`IdleEventMonitor.getIdleIntervalMillis()`**. This internal change prevents the monitoring
  application from
  unnecessary restarts when only configuration values are updated, improving stability.
- **Updated files:**
- etc/boot.ini (added line#122 #backoffice.IdleMonotor.Config0.Reload.IntervalSec=30)
- ./configuration/log4j2.xml

#### ⚙️ Configuration Changes

##### updated `log4j2.xml`

New configuration items have been added to set the server-specific idle connection thresholds:

- **`cfg_nio.properties`** added:
- `nio.server.idle.threshold.second`: Defines the connection inactivity threshold (in seconds) for the NIO server.
- **`cfg_grpc.properties`** added:
- `gRpc.server.idle.threshold.second`: Defines the connection inactivity threshold (in seconds) for the gRPC server.

### Migration Guide (Mandatory Steps for Upgrade)

1. **Remove Old Interfaces:** Delete any classes implementing `SummerRunner` or `IdleEventMonitor.IdleEventListener`.
2. **Implement New Handler:** Implement the new **`AppLifecycleListener`** or **`AppLifecycleHandler`** interface.
3. **Update Startup Logic:** Migrate the logic from the former `SummerRunner.run()` method to the new **`AppLifecycleListener.beforeApplicationStart()`** method.
4. **Configure Idle Threshold:** If you require custom idle monitoring, set the new `idle.threshold.second` configuration item in the corresponding `.properties` file.

## Version 2.6.3

- log root cause for config error
- memo with log level

## Version 2.6.2

- In case of multiple HttpClient instances, each with different ObjectMapper configuration (e.g. different date format), a default shared ObjectMapper instance was being used to
  parse the response,
  this has been changed to let each HttpClient instance has its own ObjectMapper instance by passing the ObjectMapper instance from HttpClient to RPCResult.
- gRPC client config: when trust store is not specified, user can choose default one as JDK or TrustAll
- IdleEventMonitor only start when the param threshold > 0
- log refactoring: make HTTP server and gRPC server status log triggered by pool size change when log.trace is enabled
- -domain <name> will throw exception when folder does not exist

## Version 2.6.1

- Fixed all legacy GitHub CodeQL alerts and security issues.
- Fixed all legacy GitHub Codacy Security Scan reported issues.
- Improved security - configuration behavior changed as below of HttpClientConfig, GRPCClientConfig, MqttClientConfig and AuthConfig (cfg_auth.properties)
    1. TLS protocol: Use plaintext no SSL/TLS if TLS protocol is configured as blank or empty string.
    2. Keystore: Use JDK default keystore if not specified, behavior of using 'plaintext no SSL/TLS' has been removed.
    3. Truststore: Use JDK default truststore if not specified, behavior of using `TrustManager` that accepts all certificates has been removed.
- Improved security - configuration behavior of NioConfig
    1. TLS protocol: Use plaintext no SSL/TLS if TLS protocol is configured as blank or empty string.
    2. Keystore: Required when TLS protocol is configured, otherwise throw IllegalStateException if not specified.
- Enhanced security: Replaced `secpr5121` with `secp256r1` for default `ECGenParameterSpec`.
- Enhanced security: Fixed the use of a cryptographic algorithm with insufficient key size - Threw `InvalidAlgorithmParameterException` when using a cryptographic algorithm with
  insufficient key size
  to call `EncryptionUtil.generateKeyPair()`.
- Enhanced security: Fixed polynomial regular expression used on uncontrolled data (`FormatterUtil`).
- Enhanced error handling: `PathParm` with regex inside URL will return `400 Bad Request` when regex does not match.
- Enhanced logging: Logged detailed information and stack trace for health check failure.
- Enhanced logging: Netty channel handler exception will be logged only when:
    1. run with `-debug`
    2. or caller address is in enabled whitelist or not in enabled blacklist


- Config change: `Regex.Prefix` is removed in `CallerAddressFilter`, the whitelist and blacklist no longer need a prefix to mark a value as regex.
    1. `cfg_nio.properties`


- removed: `CallerAddressFilter.Regex.Prefix`
- default value changed: `CallerAddressFilter.option=String` (was `"HostName"`) 2. `cfg_grpc.properties`
- removed: `gRpc.server.CallerAddressFilter.Regex.Prefix`
- default value changed: `gRpc.server.CallerAddressFilter.option=String` (was `"HostName"`)
- **Maven Central Repository:**
  `https://repo.maven.apache.org/maven2/org/summerboot/jexpress/2.6.1/`
  `https://central.sonatype.com/artifact/org.summerboot/jexpress/2.6.1`
- **mvnrepository.com:**
  `https://mvnrepository.com/artifact/org.summerboot/jexpress/2.6.1`

## Version 2.6.0

- **Enhanced security 1:** This change uses enhanced encryption/decryption to protect sensitive data, like passwords in config files. The 2.5.2 cannot read the current encrypted
  data by 2.5.1. It
  requires the app with 2.5.1 to decrypt to `DEC`, or deploy with `DEC`.
- to decrypt: `java -jar your-app.jar -decrypt -auth <root password> [-domain <your domain>]`
  or: `java -jar your-app.jar -decrypt -authfile <path to root password file> [-domain <your domain>]`
- **Enhanced security 2:** The default master password is no longer hardcoded. It will be loaded from `etc/master.password` file (auto create if not exists) when
  `"-authfile <path to master.password>"` is not provided to launch the app.
- **Enhanced security 3:** HTTP server supports caller address filter with regex precheck.
- **Enhanced security 4:** gRPC server supports caller address filter with regex precheck.
- **Enhanced security 5:** Added `@Log.maskDataFields` and refactoring `FormatterUtil.replaceDataField` to protect data not only in JSON format but also for sanitized JSON, XML,
  sanitized XML, and
  Form data.
- **Enhanced security 6:** Fixed `CWE-117, 331, 338, 327, 73, 90` flaws, and also verified and marked false positive CWE flaws.
- **Enhanced security 7:** Replaced `JKS` with `PKCS12`.
- Upgraded to Netty `4.2.x`.
- Refactoring CLI exit code.
- **API new:** Added `@UniqueIgnore` to mute `@Unique` check alert for expected duplicated values.
- **API new:** Added `@Inspector.name` and `@Daemon.requiredHealthChecks` (array of `@Inspector.names`, empty/null means ignore all HealthChecks). This is to set `Controller`
  and/or its methods on
  daemon mode (accessible when pause/health failed but not for specified `@Inspector.name`).
- **API renamed:**
- `@Controller.implTag` renamed to `@Controller.AlternativeName`.
- `@Service.implTag` renamed to with `@Service.AlternativeName`.
- `@Log.hideJsonStringFields`, `hideJsonNumberFields` and `hideJsonArrayFields` all renamed to with `@Log.maskDataFields`.
- `org.summerboot.jexpress.nio.server.domain.ServiceContext` renamed to `org.summerboot.jexpress.api.common.SessionContext`.
- `@ImportResource.checkImplTagUsed` renamed to `@ImportResource.whenUseAlternative`.
- `@ImportResource.loadWhenImplTagUsed` renamed to `@ImportResource.thenLoadConfig`.
- **Config removed:** `etc/boot.ini/default.interval.ConfigChangeMonitor`.
- **Config new:** `etc/boot.ini`

 ```properties
 #######################
# 3. Default Settings #
#######################
#default.ConfigChangeMonitor.Throttle.Milliseconds=100
#####################################################
# 5.1 Security Settings: keystore type and provider #
#####################################################
## keystore type for SSL/TLS, valid values: PKCS12 (default), PKCS11, JCEKS, JKS, BCFKS
#keystore.type=PKCS12
## keystore provider for SSL/TLS, valid values: null=JDK default, BC (BouncyCastle), SunJSSE, BCFIPS, etc.
## Note: BC will not verify the key password, so it is not recommended for production use.
## Note: BCFIPS is a FIPS compliant provider, which is required by some government applications.
#keystore.provider=
#########################################
# 5.2 Security Settings: message digest #
#########################################
## SHA3-224, SHA3-256 (default), SHA3-384, SHA3-512, SHA-256, SHA-384, SHA-512, etc.
## Note: MD5 and SHA-1 is a broken or risky cryptographic algorithm, see https://en.wikipedia.org/wiki/SHA-3 (section Comparison of SHA functions)
#algorithm.Messagedigest=SHA3-256
###################################################################
# 5.3 Security Settings: asymmetric key (public/private key pair) #
###################################################################
## Asymmetric key algorithm, valid values: RSA (default), DSA, EC, DiffieHellman, Ed25519, Ed448, etc.
#algorithm.Asymmetric=RSA
## Asymmetric cipher transformation, valid values: RSA/None/OAEPWithSHA-256AndMGF1Padding (default), RSA/ECB/PKCS1Padding, RSA/ECB/OAEPWithSHA-1AndMGF1Padding, RSA/ECB/OAEPWithSHA-256AndMGF1Padding, DSA/None/PKCS1Padding, EC/None/PKCS1Padding, etc.
## Note: cryptographic algorithm ECB is weak and should not be used: RSA/ECB/PKCS1Padding
#transformation.Asymmetric=RSA/None/OAEPWithSHA-256AndMGF1Padding
######################################################
# 5.4 Security Settings: symmetric key (no password) #
######################################################
## Symmetric key algorithm, valid values: AES (default), DES, DESede, Blowfish, ARCFOUR, ChaCha20, HmacMD5, HmacSHA1, HmacSHA224, HmacSHA256, HmacSHA384, HmacSHA512, HmacSHA512/224, HmacSHA512/256, HmacSHA3-224, HmacSHA3-256, HmacSHA3-384, HmacSHA3-512, RC2, etc.
#algorithm.Symmetric=AES
## key size in bits for symmetric key generation, algorithms may have different key size requirements.
#length.SymmetricKey.Bits=256
## Symmetric cipher transformation, valid values: AES/GCM/NoPadding (default, for modern applications), AES/CBC/PKCS5Padding (more compatible with older systems), AES/CBC/NoPadding, AES/CTR/NoPadding, AES/CFB/NoPadding, DES/CBC/PKCS5Padding, DESede/CBC/PKCS5Padding, Blowfish/CBC/PKCS5Padding, etc.
## Note: do not use AES/CBC, and AES/GCM/PKCS5Padding is no longer supported in Java17 - https://docs.oracle.com/en/java/javase/17/docs/api/java.base/javax/crypto/Cipher.html
#transformation.Symmetric=AES/GCM/NoPadding
## AuthenticationTag size in bits for symmetric key generation, algorithms may have different AuthenticationTag size requirements.
#length.SymmetricKey.AuthenticationTag.Bits=128
## IV size in bits for symmetric key generation, algorithms may have different IV size requirements.
#length.symmetricKey.InitializationVector.Bytes=12
#####################################################
# 5.5 Security Settings: secret key (with password) #
#####################################################
## Symmetric key factory generation algorithm, valid values: PBKDF2WithHmacSHA256 (default), PBKDF2WithHmacSHA512, PBKDF2WithHmacSHA1, etc.
#algorithm.SecretKey=PBKDF2WithHmacSHA256
## key size in bits for symmetric key generation, algorithms may have different key size requirements.
#length.algorithm.SecretKey.Bits=256
## salt size in bytes for symmetric key generation, algorithms may have different salt size requirements.
#length.algorithm.SecretKey.Salt.Bits=16
## for symmetric key generation, algorithms may have different iteration requirements.
#count.algorithm.SecretKey.iteration=310000
 ```

- **Config new:** `cfg_nio.properties`
- `ping.sync.HealthStatus.requiredHealthChecks`
- `ping.sync.PauseStatus`
- `ping.sync.showRootCause`
- `nio.WebSocket.Compress.maxAllocation`
- `nio.JAX-RS.fromJson.autoBeanValidation` (default true to enable Bean Validation by default for `@Controller` methods, no need to add `@Valid`)
- `nio.JAX-RS.toJson.showRefInServiceError`
- **Config renamed:** DB config use jakarta to replace hibernate
- `jakarta.persistence.jdbc.url=`
- `jakarta.persistence.jdbc.user=`
- `jakarta.persistence.jdbc.password=DEC(changeit)`
- `jakarta.persistence.jdbc.driver=com.mysql.jdbc.Driver`
- **Enhancement:** Replaced space with `_` in log file name.
- **Added:** app CLI `-debug` for debug mode.
- **Enhancement:** Added `IdleEventMonitor` and `IdleEventMonitor.IdleEventListener` to enable the app to handle gRPC/RESTFul idle event.
- **Enhancement:** HttpClient proxy config.
- **Enhancement:** Refactoring `RPCResult`:
    1. Supporting multiple error response types.
    2. Enabled Bean Validation by default.


- **Enhancement:** Enabled Bean Validation by default for `@Controller` methods, no need to add `@Valid`.
- **Enhancement:** `Err` with args.
- **Enhancement:** Added `nio.JAX-RS.toJson.showRefInServiceError` in `cfg_nio.properties`, default false to not show ref field in JSON/XML response.
- **Enhancement:** Verified Bearer Token if provided in request header for regardless of a `@Controller` method is role-based or not.
- **Enhancement:** Added `GrpcTestBase` for gRPC test (usage and example see
  `https://github.com/SummerBootFramework/jExpressDemo-HelloSummer/blob/main/HelloSummer-demo02/src/test/java/test/integration/grpc/GrpcTest.java`)
- 2-way TLS (server and client verify each other's certificate)
- Client verify server certificate, server trusts all client certificates.
- Server verify server certificate, client trusts all client certificates.
- Server and client trust all certificates.
- Server does NOT trust the client certificate, client trusts the server certificate; this will fail with `StatusRuntimeException (UNAVAILABLE: ssl exception)`.
- Client does NOT trust the server certificate, server trusts the server certificate; this will fail with `StatusRuntimeException (UNAVAILABLE: io exception)`.
- **Maven Central Repository:**
  `https://repo.maven.apache.org/maven2/org/summerboot/jexpress/2.6.0/`
  `https://central.sonatype.com/artifact/org.summerboot/jexpress/2.6.0`
- **mvnrepository.com:**
  `https://mvnrepository.com/artifact/org.summerboot/jexpress/2.6.0`

## Version 2.5.1

- Replaced `String.format(0x%02X, i)` with a better-performance API, 100 times faster via byte operations: `10k` loads performance: `317ms` vs `2ms`.
- `@Config` added `boolean trim` (default=`true`) flag to allow configuration items to keep space when `trim=false`.

## Version 2.5.0

- **Virtual Thread:** And the four (`VirtualThread`, `CPU`, `IO`, `Mixed`) modes are supported in the configuration file for HTTP server, HTTP client, gRPC server, and BackOffice.

## Version 2.4.18

- `BootController.login` will call `preLogin()` and `postLogin()` before and after signing JWT.

## Version 2.4.17

- Backward compatible with JWT and configurable in `etc/boot.ini`.

## Version 2.4.16

- Changed `BootJobListener` log level to `DEBUG` (configurable in `etc/boot.conf` section 4.2 `naming.log4j2.jboListenerLogLevel`).
- `ServiceContext.reset()` renamed to `resetResponseData()`. It only resets response data, not the status.

## Version 2.4.13

- `BootHttpFileUploadHandler<T>.T onFileUploaded()` accepts return object `T`.
- Enhanced `HealthMonitor` with email alert.
- Enhanced logging.
- Replaced Glassfish EL impl with Tomcat Embed EL.
- Enhanced GRPC client, supported dynamic configuration change.
- Enhanced email alert and logging.
- Migrated to `jjwt 0.12`.

## Version 2.4.10

- Fixed: Renaming a config file will pause/resume service.
- Added CLI: `-psv <envId>`.
- Refactored: `BootHttpFileUploadHandler`.
- HttpClient: Remote HTTP response status will not be set to the response status of `ServiceContext`.
- Supported ISO9601 offset with no colon.
- `PingHandler` returns `502 Bad Gateway` when service is paused; `503 Service Unavailable` when health check failed.
- `HealthInspector` can set log level and status of pause/healthcheck.
- Removed `BootHealthInspectorImpl.java`, replaced with newly added `@DefaultHealthInspector`.
- `NioServer` only logs status on change.
- Service pause by multiple reasons via password, and can only be resumed by all those reasons via correct password.

## Version 2.4.9

- Enabled configurable `TimeZone` for JSON parser in both Nio and Http config.
- `afterProcess` only gets triggered when `beforeProcess` succeeds.

## Version 2.4.8

- Added `ServiceContext.report()` and `ServiceContext.report(StringBuilder)`.
- `BootCache.debounced()` supports `TimeUnit`.

## Version 2.4.7

- Added `afterService()` into `HttpLifecycleListener`, called after sending a response to the client, before starting logging.

## Version 2.4.6

- Recognized `LocalDate` as JAX-RS parameter type.

## Version 2.4.5

- **Refactoring:** `SummerInitializer` init before and after `Ioc` is initialized.
- **Enhancement:** Rejected with `503` asap when paused or health check failed, unless `@Controller` or its method has `@Daemon`.

## Version 2.4.4

- **Enhancement:** Command line arguments ending with `/r` by mistake in service script no longer impact the application.

## Version 2.4.3

- **Fixed:** Version updated.
- **Enhancement:** `generateTemplate` follows parent first order.
- **Refactoring:** HTTP Client classes moved to `org.summerboot.jexpress.integration.http`.
- **New:** Released MQTT client to public.

## Version 2.4.2

- Supported multiple `@Ping`.
- Configured `ObjectMapper` with timezone specified in `etc/boot.ini#backoffice.jsonParser.TimeZone`.
- Enhanced error handling: Http decoder failed (error code 11) and File download.
- Enhanced `@FormParam` processing.
- Other than `j_security_check`, also supported `POST ${context-root}/login` with JSON request in `BootController {"username" : "value", "password" : "value"}`.
- Let the controller layer handle LDAP escape.
- Logged both raw and decoded uri.
- Refactored lifecycle/exception listeners/handlers to `org.summerboot.jexpress.boot.lifecycle`.

## Version 2.4.1

- Enabled `@jakarta.validation.constraints.Pattern` for RESTFul api parameters: `PathParam`, `MatrixParam`, `QueryParam`, `FormParam`, `HeaderParam`, and `CookieParam`.
- Fixed: cli `-decrypt` generates `cfg_grpc.properties` even if there is no gRPC impl.
- Log trace enable on `org.summerboot.jexpress.api.rest.BootHttpRequestHandler` will override `@org.summerboot.jexpress.annotation.rest.Log` settings to log all requests and
  responses.
- Reformatted Java source code via IDEA default formatter.

## Version 2.3.13

- Added `etc/boot.ini`: `log.traceWithSystemOut` (default = `false`).
- Application start with log trace.
- Auto generated `temp` dir for file uploading.
- Show internal error message in the log.

## Version 2.3.12

- Enabled customized delimiter of collection in `@Config` with new `collectionDelimiter` field.
- Enhanced logging: `ServiceError.ref` changed to `String` from `long`: replaced hit with transaction id (server session id + hit).
- Monthly security patch.

## Version 2.3.11

- No internal error will be sent to the client.
- `@Scheduled` supports dynamic config via specifying a private static field.
- Monthly security patch.

## Version 2.3.10

- `HealthMonitor` will send an email alert when status changes without debouncing.
- `HealthMonitor` will send an email alert when inspection failed with debouncing.

## Version 2.3.9

- `TPE` with name thread pool by `NamedDefaultThreadFactory`.
- Supports `org.quartz` with `@Scheduled`.
- Supports `org.quartz` with Guice IoC.
- Supports `org.quartz` with Guice `@Singleton`.
- Supports `logId`.
- Refactored `changeit` to `Constant`.

## Version 2.3.8

- `BootAuthenticator<T>` implements `Authenticator`, `ServerInterceptor` to support gRPC jwt with the same logic as the Web server.
- Fixed gRPC jwt is required by `ServerInterceptor` issue.
- Fixed gRPC client `overrideAuthority` issue:
    1. certificates with no Subject Alternative Names (SAN) caused `gRpc.client.ssl.overrideAuthority` not working, because SAN empty will DNS name is empty string as `""` in
       `sun.security.util.HostnameChecker.matchDNS()`.
    2. `BootLoadBalancerProvider.authority` is the remote server DNS name, cannot use CSV format.
- Threw `UnsupportedOperationException` when LDAP or JWT is not configured.
- Hid the cause from sending to the client.
- Fixed duplicated `@Ping` error message showing default Ping.
- Added `etc/boot.conf` to enable the user to override boot error codes.
- Supported multiple `callerRootPackageNames`.
- Added `TimeoutAlert` to catch entropy issue (`cat /dev/random`).
- Fixed `NioCinfig` load `docrootDir` with double `"run/run"` when run from the current root folder.
- Added `ServiceContext.file(String)`.
- JWT TTL can be overridden by the Caller.
- `NioHttpUtil.WebResourceCache` as `SimpleLocalCacheImpl`.

## Version 2.3.7

- Empty configuration value in config file will result in field value = `null`.
- Cleaned up `GRPCServerConfig`.
- Cleaned up `NioCinfig`.
- JSON/XML request will not receive HTML error when web resource is enabled.
- Moved template files to `org/summerboot/jexpress/template/`.
- Generated `jwt_public.key` and `jwt_private.key` when auth is enabled.
- Refactored `cfg_auth.properties`.
- `@Config` added `predefinedValue`.
- Added `JPAConfig`.
- `cfg_smtp.properties`:
- `mail.smtp.user.displayname` replaced `mail.smtp.userName`.
- `mail.smtp.user.password` replaced `mail.smtp.pwd`.
- Fixed `@Service(named + implTag)` as key causing combination duplicated false alert error.
- Refactored `IoC` memo.
- Added `type` to `@Service(binding = ChannelHandler.class, type=)`.
- Created configuration folder if not exists.

TODO: JSR356

## Version 2.3.6

- Auto-generated HTTP error page by status code when running as a web server.
- Enabled testing with programmatically starting/shutting down a server multiple times.
- Enabled auto-start NIO service via `cfg`.
- Enabled auto-start gRPC service via `cfg`.
- Enabled gRPC server binding on multiple NICs.
- Enabled gRPC with Bearer token.
- Enabled gRPC client-side load balancing.
- Added `SocketAddress` as a config type.
- Called `SummerRunner.run` before `HealthInspector.ping()`.
- Fixed `JMX` shutdown issue.
- Fixed web server cannot handle invalid file name issue.
- Fixed `multi-binding-binding` duplicated key issue.
- Fixed password contains `()` issue.

