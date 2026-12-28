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
package org.summerboot.jexpress.boot;

import com.google.inject.Inject;
import com.google.inject.Injector;
import com.google.inject.Module;
import io.grpc.BindableService;
import io.grpc.ServerInterceptor;
import io.grpc.ServerServiceDefinition;
import org.apache.commons.cli.CommandLine;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.core.Appender;
import org.apache.logging.log4j.core.Filter;
import org.apache.logging.log4j.core.appender.ConsoleAppender;
import org.apache.logging.log4j.core.filter.LevelRangeFilter;
import org.quartz.Scheduler;
import org.quartz.SchedulerException;
import org.summerboot.jexpress.api.common.BootErrorCode;
import org.summerboot.jexpress.api.mail.PostOffice;
import org.summerboot.jexpress.boot.config.ConfigUtil;
import org.summerboot.jexpress.boot.lifecycle.app.AppLifecycleListener;
import org.summerboot.jexpress.boot.lifecycle.app.IdleEventMonitor;
import org.summerboot.jexpress.boot.lifecycle.app.ShutdownCoordinator;
import org.summerboot.jexpress.infra.grpc.server.GrpcServer;
import org.summerboot.jexpress.infra.grpc.server.config.GrpcServerConfig;
import org.summerboot.jexpress.infra.metrics.NioStatusListener;
import org.summerboot.jexpress.infra.metrics.jmx.InstrumentationMgr;
import org.summerboot.jexpress.infra.netty.NioChannelInitializer;
import org.summerboot.jexpress.infra.netty.NioServer;
import org.summerboot.jexpress.infra.netty.config.NioConfig;
import org.summerboot.jexpress.integration.HealthMonitor;
import org.summerboot.jexpress.integration.scheduling.quartz.QuartzUtil;
import org.summerboot.jexpress.util.concurrent.Timeout;
import org.summerboot.jexpress.util.i18n.I18n;
import org.summerboot.jexpress.util.runtime.ApplicationUtil;

import java.io.File;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * In Code We Trust
 *
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
abstract public class SummerApplication extends SummerBigBang {

    @Inject
    protected InstrumentationMgr instrumentationMgr;
    protected NioServer httpServer;
    protected List<GrpcServer> grpcServerList = new ArrayList<>();
    @Inject
    protected PostOffice postOffice;
    @Inject
    protected AppLifecycleListener appLifecycleListener;
    protected boolean memoLogged = false;

    private SummerApplication(Class callerClass, Module userOverrideModule, String... args) {
        super(callerClass, userOverrideModule, args);
    }

    /**
     * Might not work on Non HotSpot VM implementations.
     *
     * @param <T>
     * @return
     */
    public static <T extends SummerApplication> T run() {
        Module userOverrideModule = null;
        return run(userOverrideModule);
    }

    /**
     * @param callerClass
     * @param args
     */
    public static void run(Class callerClass, String[] args) {
        Module userOverrideModule = null;
        run(callerClass, userOverrideModule, args);
    }

    /**
     * Might not work on Non Hotspot VM implementations.
     *
     * @param <T>
     * @param userOverrideModule
     * @return
     */
    public static <T extends SummerApplication> T run(Module userOverrideModule) {
        String[] mainCommand = ApplicationUtil.getApplicationArgs();
        int size = mainCommand.length;
        String[] args = size > 0 ? new String[size - 1] : ApplicationUtil.EMPTY_ARGS;
        String mainClassName = mainCommand[0];
        System.arraycopy(mainCommand, 1, args, 0, size - 1);
        Class callerClass = null;
        StackTraceElement[] stackTrace = new RuntimeException().getStackTrace();
        for (StackTraceElement stackTraceElement : stackTrace) {
            if ("main".equals(stackTraceElement.getMethodName())) {
                try {
                    callerClass = Class.forName(stackTraceElement.getClassName());
                    break;
                } catch (ClassNotFoundException ex) {
                    // ingore, try next stack trace element
                }
            }
        }
        if (callerClass == null) {
            try {
                callerClass = Class.forName(mainClassName);
            } catch (ClassNotFoundException ex) {
                // ingore, try next stack trace element
            }
        }
        if (callerClass == null) {
            throw new RuntimeException("Failed to find the caller class");
        }
        return run(callerClass, userOverrideModule, args);
    }

    /**
     * @param <T>
     * @param args
     * @return
     */
    public static <T extends SummerApplication> T run(String[] args) {
        Module userOverrideModule = null;
        return run(userOverrideModule, args);
    }

    /**
     * @param <T>
     * @param args
     * @param userOverrideModule
     * @return
     */
    public static <T extends SummerApplication> T run(Module userOverrideModule, String[] args) {
        Class callerClass = null;
        StackTraceElement[] stackTrace = new RuntimeException().getStackTrace();
        for (StackTraceElement stackTraceElement : stackTrace) {
            if ("main".equals(stackTraceElement.getMethodName())) {
                try {
                    callerClass = Class.forName(stackTraceElement.getClassName());
                    break;
                } catch (ClassNotFoundException ex) {
                    // ingore, try next stack trace element
                }
            }
        }
        if (callerClass == null) {
            throw new RuntimeException("Failed to find the caller class");
        }
        return run(callerClass, userOverrideModule, args);
    }

    /**
     * @param <T>
     * @param callerClass
     * @param userOverrideModule
     * @param argsStr
     * @return
     */
    public static <T extends SummerApplication> T run(Class callerClass, Module userOverrideModule, String argsStr) {
        String[] args = argsStr.split(" ");
        return run(callerClass, userOverrideModule, args);
    }

    /**
     * @param <T>
     * @param callerClass
     * @param userOverrideModule
     * @param args
     * @return
     */
    public static <T extends SummerApplication> T run(Class callerClass, Module userOverrideModule, String[] args) {
        SummerApplication app = new SummerApplication(callerClass, userOverrideModule, args) {
        };
        app.start();
        return (T) app;
    }

    /**
     * @param <T>
     * @param callerClass
     * @param userOverrideModule
     * @param argsStr
     * @return
     */
    public static <T extends SummerApplication> T unittest(Class callerClass, Module userOverrideModule, String argsStr) {
        String[] args = argsStr.split(" ");
        return unittest(callerClass, userOverrideModule, args);
    }

    /**
     * @param <T>
     * @param callerClass
     * @param userOverrideModule
     * @param args
     * @return
     */
    public static <T extends SummerApplication> T unittest(Class callerClass, Module userOverrideModule, String... args) {
        SummerApplication app = new SummerApplication(callerClass, userOverrideModule, args) {
        };
        app.traceConfig();
        return (T) app;
    }

    public List<GrpcServer> getGrpcServers() {
        return grpcServerList;
    }

    public NioServer getHTTPServers() {
        return httpServer;
    }

    @Override
    protected Class getAddtionalI18n() {
        return null;
    }

    protected void traceConfig() {
        log.trace("");
        if (!memoLogged) {
            final String tag = "\t- sys.prop.";
            memo.append(BootConstants.BR).append(tag).append(BootConstants.SYS_PROP_LOGID).append(" = ").append(System.getProperty(BootConstants.SYS_PROP_LOGID));
            memo.append(BootConstants.BR).append(tag).append(BootConstants.SYS_PROP_LOGFILEPATH).append(" = ").append(System.getProperty(BootConstants.SYS_PROP_LOGFILEPATH));
            memo.append(BootConstants.BR).append(tag).append(BootConstants.SYS_PROP_LOGFILENAME).append(" = ").append(System.getProperty(BootConstants.SYS_PROP_LOGFILENAME));
            memo.append(BootConstants.BR).append(tag).append(BootConstants.SYS_PROP_SERVER_NAME).append(" = ").append(System.getProperty(BootConstants.SYS_PROP_SERVER_NAME));
            memo.append(BootConstants.BR).append(tag).append(BootConstants.SYS_PROP_APP_PACKAGE_NAME).append(" = ").append(System.getProperty(BootConstants.SYS_PROP_APP_PACKAGE_NAME));

            memo.append(BootConstants.BR).append("\t- start: PostOffice=").append(postOffice.getClass().getName());
            //memo.append(BootConstant.BR).append("\t- start: ConfigChangeListener=").append(configChangeListener.getClass().getName());
            memo.append(BootConstants.BR).append("\t- start: InstrumentationMgr=").append(instrumentationMgr.getClass().getName());
            memoLogged = true;
        }
        log.trace(() -> memo.toString());
    }

    public record AppContext(String appVersion,
                             CommandLine cli,
                             File configDir,
                             Injector guiceInjector,
                             PostOffice postOffice) {
    }

    private AppContext appContext;
    private final List<ShutdownCoordinator.Registration> schedulerRegistrations = new ArrayList<>(); // REF284-R3M1

    public AppContext getRunnerContext() {
        return appContext;
    }

    /**
     * run application with ping enabled, URI as webApiContextRoot +
     * loadBalancerHealthCheckPath
     */
    public AppContext start() {
        log.trace("");
        traceConfig();
        if (appLifecycleListener != null) {
            ConfigUtil.setConfigChangeListener(appLifecycleListener);
        }

        appContext = new AppContext(super.appVersion, cli, userSpecifiedConfigDir, guiceInjector, postOffice);

        //1. init email
        log.trace("1. init email");
        if (postOffice != null) {
            postOffice.setAppVersion(super.appVersion);
        }
        if (appLifecycleListener != null) {
            // REF284-R3M1: the APPLICATION phase of the shutdown of the process: after the servers drained, before what the application uses is closed (it was a hook of its own, that ran while the servers
            // drained and the resources were closed, and only with a PostOffice). One application of the process is told: the last one that started
            ShutdownCoordinator.JVM.register(ShutdownCoordinator.Phase.APPLICATION, "AppLifecycleListener.onApplicationStop",
                    timeLeftMillis -> appLifecycleListener.onApplicationStop(appContext, super.appVersion));
            HealthMonitor.setAppLifecycleListener(appLifecycleListener);
        }
        try {
            // 2. initialize JMX instrumentation
            log.trace("2. initialize JMX instrumentation");
            if (instrumentationMgr != null/* && isJMXRequired()*/) {
                instrumentationMgr.start(BootConstants.VERSION);
            }

            // 3a. runner.run
            //@Deprecated
//            for (SummerRunner summerRunner : summerRunners) {
//                summerRunner.run(appContext);
//            }
            log.trace("3a. LifecycleListener.beforeApplicationStart");
            if (appLifecycleListener != null) {
                appLifecycleListener.beforeApplicationStart(appContext);
            }
            // 3b. start scheduler
            log.trace("3b. start scheduler");
            if (schedulerTriggers > 0) {
                scheduler.start();
                // REF284-R3M1: the shutdown of the process: no job is fired from its ANNOUNCE phase, the jobs that run are waited for in its DRAIN phase, with the requests (the scheduler was not shut down: the
                // jobs were cut when the JVM halted, while what they used was closed)
                final Scheduler started = scheduler;
                schedulerRegistrations.add(ShutdownCoordinator.JVM.register(ShutdownCoordinator.Phase.ANNOUNCE, "Quartz.standby", timeLeftMillis -> started.standby()));
                schedulerRegistrations.add(ShutdownCoordinator.JVM.register(ShutdownCoordinator.Phase.DRAIN, "Quartz", timeLeftMillis -> started.shutdown(true)));
                StringBuilder sb = new StringBuilder();
                sb.append("Scheduled jobs next fire time by ").append(schedulerTriggers).append(" triggers: ");
                QuartzUtil.getNextFireTimes(scheduler, sb);
                log.info(() -> sb.toString());
            }

            // 4. health inspection
            log.trace("4. health check");
            String serviceStatus = HealthMonitor.start(appContext, true, guiceInjector);

            long timeoutMs = BackOffice.agent.getProcessTimeoutMilliseconds();
            String timeoutDesc = BackOffice.agent.getProcessTimeoutAlertMessage();
            StringBuilder startingMemo = new StringBuilder();
            // 5a. start server: gRPC
            if (hasGrpcImpl) {
                log.trace("5a. start server: gRPC hasGrpcImpl.bs={}", grpcBindableServiceImplClasses);
                log.trace("5a. start server: gRPC hasGrpcImpl.ssd={}", grpcServerServiceDefinitionImplClasses);
                ServerInterceptor serverInterceptor = super.guiceInjector.getInstance(ServerInterceptor.class);
                //2. init gRPC server
                GrpcServerConfig grpcServerConfig = GrpcServerConfig.cfg;
                List<InetSocketAddress> bindingAddresses = grpcServerConfig.getBindingAddresses();
                NioStatusListener nioListener = super.guiceInjector.getInstance(NioStatusListener.class);
                boolean doReport = true;
                for (InetSocketAddress bindingAddress : bindingAddresses) {
                    String host = bindingAddress.getAddress().getHostAddress();
                    int port = bindingAddress.getPort();
                    log.trace("5a. binding gRPC on {}:{}", host, port);
                    try (var a = Timeout.watch("starting gRPC Server at " + host + ":" + port, timeoutMs).withDesc(timeoutDesc)) {
                        boolean useVirtualThread = grpcServerConfig.getTpeThreadingMode().equals(GrpcServerConfig.ThreadingMode.VirtualThread);
                        // REF283-5
                        GrpcServer grpcServer = new GrpcServer(host, port, grpcServerConfig.getKmf(), grpcServerConfig.getTmf(), grpcServerConfig.getTlsProtocols(), grpcServerConfig.getTlsGroups(), grpcServerConfig.getTlsCipherSuites(), grpcServerConfig.getSslProvider(), grpcServerConfig.getBizExecutor(), useVirtualThread, doReport, nioListener, serverInterceptor);
                        grpcServer.overrideDefaultConfig(grpcServerConfig);
                        doReport = false;
                        for (Class<? extends BindableService> c : grpcBindableServiceImplClasses) {
                            BindableService impl = guiceInjector.getInstance(c);
                            grpcServer.registerService(impl);
                        }
                        for (Class<ServerServiceDefinition> c : grpcServerServiceDefinitionImplClasses) {
                            ServerServiceDefinition impl = guiceInjector.getInstance(c);
                            grpcServer.registerService(impl);
                        }
                        if (grpcServerConfig.isAutoStart()) {
                            grpcServer.start(startingMemo);
                        }
                        grpcServerList.add(grpcServer);
                    }
                }
                if (appLifecycleListener != null) {
                    IdleEventMonitor.start(GrpcServer.IDLE_EVENT_MONITOR, appLifecycleListener);
                }
            }

            // 5b. start server: HTTP
            log.trace("5b. start server: HTTP hasControllers={}", hasControllers);
            if (hasControllers && NioConfig.cfg.isAutoStart()) {
                try (var a = Timeout.watch("starting Web Server", timeoutMs).withDesc(timeoutDesc)) {
                    NioChannelInitializer channelInitializer = super.guiceInjector.getInstance(NioChannelInitializer.class);
                    NioStatusListener nioListener = super.guiceInjector.getInstance(NioStatusListener.class);
                    httpServer = new NioServer(channelInitializer.init(guiceInjector, channelHandlerNames), nioListener);
                    httpServer.bind(NioConfig.cfg, startingMemo);
                    if (appLifecycleListener != null) {
                        IdleEventMonitor.start(NioServer.IDLE_EVENT_MONITOR, appLifecycleListener);
                    }
                }
            }

            // 6. announcement
            startingMemo.append(BootConstants.BR).append(serviceStatus);
            startingMemo.append(BootConstants.BR).append("pid#" + BootConstants.PID);
            log.info(() -> I18n.info.launched.format(userSpecifiedResourceBundle, appVersion + " pid#" + BootConstants.PID) + serviceStatus); // REF269-2
            if (appLifecycleListener != null) {
                appLifecycleListener.onApplicationStart(appContext, super.appVersion, startingMemo.toString());
            }
        } catch (java.net.BindException ex) {// from NioServer
            log.fatal(ex + BootConstants.BR + BackOffice.agent.getPortInUseAlertMessage(), ex);
            ApplicationUtil.RTO(BootErrorCode.RTO_BINDING_ERROR, null, null);
        } catch (Throwable ex) {
            Throwable cause = ExceptionUtils.getRootCause(ex);
            if (cause instanceof java.net.BindException) {// from gRPC server
                log.fatal(ex + BootConstants.BR + BackOffice.agent.getPortInUseAlertMessage(), ex);
            } else {
                log.fatal(I18n.info.unlaunched.format(userSpecifiedResourceBundle, appVersion), ex); // REF269-2
            }
            ApplicationUtil.RTO(BootErrorCode.RTO_UNKNOWN_ERROR, null, null);
        } finally {
            // show prompt only with default log4j2.xml in case user is not familiar with log4j2.xml (only one ConsoleAppender with maxLevel is NOT "ALL"), no prompt if user modify the default log4j2.xml due to user knows what he/she is doing
            String prompt = null;
            try {
                org.apache.logging.log4j.core.Logger c = (org.apache.logging.log4j.core.Logger) log;
                Map<String, Appender> as = c.getContext().getConfiguration().getAppenders();
                int countConsoleAppender = 0;
                for (Map.Entry<String, Appender> entry : as.entrySet()) {
                    Appender appender = entry.getValue();
                    if (appender instanceof ConsoleAppender sa) {
                        countConsoleAppender++;
                        if (countConsoleAppender > 1) {
                            prompt = null;
                            break;
                        }
                        //ConsoleAppender sa = (ConsoleAppender) appender;
                        Filter f = sa.getFilter();
                        if (f instanceof LevelRangeFilter lrf) {
                            Level maxLevel = lrf.getMaxLevel();
                            if (!Level.ALL.equals(maxLevel)) {
                                prompt = "\nTo show logs in console, please edit " + this.userSpecifiedConfigDir + File.separator
                                        + "log4j2.xml \n\t<Configuration ...>\n\t  <Appenders>\n\t    <Console name=\"" + sa.getName() + "\" target=\"" + sa.getTarget() + "\">\n\t      <LevelRangeFilter maxLevel=\"" + maxLevel + "\"/>\n\tchange around line#13: set maxLevel=\"" + Level.ALL + "\"";
                            }
                        }
                    }
                }
            } catch (Exception ex) {
                log.error("Failed to inspect " + this.userSpecifiedConfigDir + File.separator + "log4j2.xml", ex);
            }
            if (prompt != null) {
                System.out.println(prompt);
            }
        }
        return appContext;
    }

    /**
     * Stops the servers, JMX and the scheduler of this application. REF284-R3M1: it is not the shutdown of the process ({@link ShutdownCoordinator}, the hook of the JVM: the executors, the clients, the resources of the
     * configurations, the logs), an application can be started again in the same JVM (the tests do).
     */
    public void shutdown() {
        log.trace("");
        if (grpcServerList != null && !grpcServerList.isEmpty()) {
            for (GrpcServer grpcServer : grpcServerList) {
                grpcServer.shutdown();
            }
        }
        if (httpServer != null) {
            httpServer.shutdown();
        }
        if (instrumentationMgr != null) {
            instrumentationMgr.shutdown();
        }
        schedulerRegistrations.forEach(ShutdownCoordinator.Registration::unregister);
        schedulerRegistrations.clear();
        if (scheduler != null) {
            try {
                scheduler.shutdown();
            } catch (SchedulerException ex) {
                log.warn("Failed to shoutdown scheduler", ex);
            }
        }
    }
}
