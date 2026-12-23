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
package org.summerboot.jexpress.integration.jpa.config;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.zaxxer.hikari.HikariDataSource;
import com.zaxxer.hikari.HikariPoolMXBean;
import jakarta.persistence.EntityManager;
import org.hibernate.SessionFactory;
import org.hibernate.boot.Metadata;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistry;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.hibernate.cfg.Environment;
import org.hibernate.engine.jdbc.connections.spi.ConnectionProvider;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.summerboot.jexpress.annotation.config.ConfigHeader;
import org.summerboot.jexpress.boot.BootConstants;

import java.time.Duration;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
abstract public class JpaHibernateConfig extends JpaConfig {

    public static void main(String[] args) {
        class a extends JpaHibernateConfig {
        }
        String t = generateTemplate(a.class);
        System.out.println(t);
    }

    @ConfigHeader(title = "1. Hibernate properties for Database Connection",
            callbackMethodName4Dump = "generateTemplate_JPAConnection")
    protected final String dummyfield4annotion1 = null;

    protected void generateTemplate_JPAConnection(StringBuilder sb, Properties currentValues) {
        appendCurrentValue(Environment.JAKARTA_JDBC_URL, currentValues, "", sb);
        appendCurrentValue(Environment.JAKARTA_JDBC_USER, currentValues, "", sb);
        appendCurrentValue(Environment.JAKARTA_JDBC_PASSWORD, currentValues, "DEC(" + DESC_PLAINPWD + ")", sb);
        appendCurrentValue(Environment.JAKARTA_JDBC_DRIVER, currentValues, "", sb);

        appendCurrentValue(Environment.DIALECT, currentValues, "", sb, true);
        appendCurrentValue(Environment.SHOW_SQL, currentValues, "false", sb, true);
        appendCurrentValue(Environment.HBM2DDL_AUTO, currentValues, "none", sb, true);
        appendCurrentValue("hibernate.proc.param_null_passing", currentValues, "true", sb);

        appendCurrentValue(Environment.LOADED_CLASSES, currentValues, "", sb, true);
    }

    @ConfigHeader(title = "2. Connection Pool",
            callbackMethodName4Dump = "generateTemplate_ConnectionPool")
    protected final String dummyfield4annotion2 = null;

    protected void generateTemplate_ConnectionPool(StringBuilder sb, Properties currentValues) {
        sb.append("# Note: Maximum waiting time for a connection from the pool" + BootConstants.BR);
        appendCurrentValue("hibernate.hikari.connectionTimeout", currentValues, "30000", sb);

        sb.append("# Note: Minimum number of ideal connections in the pool" + BootConstants.BR);
        appendCurrentValue("hibernate.hikari.minimumIdle", currentValues, "10", sb);

        sb.append("# Note: Maximum number of actual connection in the pool" + BootConstants.BR);
        appendCurrentValue("hibernate.hikari.maximumPoolSize", currentValues, "10", sb);

        sb.append("# Note: Maximum time that a connection is allowed to sit ideal in the pool" + BootConstants.BR);
        appendCurrentValue("hibernate.hikari.idleTimeout", currentValues, "600000", sb);

        sb.append("# Note: enables Java Management Extensions (JMX) MBeans for the HikariCP connection pool, " +
                "allowing real-time monitoring of metrics like active/idle connections and pool usage. " +
                "It is essential for tracking pool health but must be enabled explicitly as it defaults to false" + BootConstants.BR);
        appendCurrentValue("hibernate.hikari.registerMbeans", currentValues, "false", sb);
    }

    //protected static volatile Logger log = null;
    @JsonIgnore
    protected volatile SessionFactory sessionFactory;

    /**
     * REF284-R3C1: the SessionFactory instances that a reload replaced, and that wait for the requests that still use them, see {@link #retire(SessionFactory)}
     */
    @JsonIgnore
    protected final Set<SessionFactory> retiredSessionFactories = ConcurrentHashMap.newKeySet();

    /**
     * REF284-R3C1: how often a SessionFactory that a reload replaced is looked at, until it is closed
     */
    protected static final long RETIRE_POLL_MILLIS = 200;

    protected JpaHibernateConfig() {
    }

    @Override
    protected void buildEntityManagerFactory() {
        try {
            SessionFactory old = sessionFactory;
            sessionFactory = newSessionFactory();
            if (old != null) {
                // REF284-R3C1: it was closed here at once, and HikariCP aborts the connections that are in use when it is closed: a reload of the file failed the transactions in progress
                logger.warn("the jpa SessionFactory is replaced due to config changed, the previous one is closed when the requests that use it are done");
                retire(old);
            }
        } finally {
            if (settings.get(Environment.JAKARTA_JDBC_PASSWORD) != null) {
                settings.put(Environment.JAKARTA_JDBC_PASSWORD, BootConstants.LOGGING_PROTECTED_CONTENT_REPLACEMENT);// protect password from being logged
            }
            /*if (settings.get(Environment.PASS) != null) {
                settings.put(Environment.PASS, BootConstants.LOGGING_PROTECTED_CONTENT_REPLACEMENT);// protect password from being logged
            }*/
        }
    }

    /**
     * REF284-R3C1: builds a SessionFactory with {@link #settings} and {@link #entityClasses}. When the build fails, the service registry is destroyed, and with it the connection pool that it may have started (a
     * file that failed its check on a temporary instance kept that pool open)
     *
     * @return a new SessionFactory
     */
    protected SessionFactory newSessionFactory() {
        //build EMF
        //EntityManagerFactory emf = new EntityManagerFactoryBuilderImpl(new PersistenceUnitInfoDescriptor(null), settings).build();
        //build SessionFactory
        StandardServiceRegistryBuilder registryBuilder = new StandardServiceRegistryBuilder();
        registryBuilder.applySettings(settings);
        StandardServiceRegistry registry = registryBuilder.build();
        try {
            MetadataSources sources = new MetadataSources(registry);
            entityClasses.forEach(sources::addAnnotatedClass);
            Metadata metadata = sources.getMetadataBuilder().build();
            return metadata.getSessionFactoryBuilder().build();
        } catch (RuntimeException | Error ex) {
            try {
                StandardServiceRegistryBuilder.destroy(registry);
            } catch (RuntimeException destroyFailure) {
                ex.addSuppressed(destroyFailure);
            }
            throw ex;
        }
    }

    /**
     * REF284-R3C1: closes a SessionFactory that a reload replaced when the requests that took an EntityManager of it before the reload are done with it: when its connection pool has no connection in use
     * (HikariCP, looked at after {@link #retireMinWait()}), at the latest after {@link #retireMaxWait()}. {@link #shutdown()} closes it at once
     *
     * @param old the SessionFactory that a reload replaced
     */
    protected void retire(SessionFactory old) {
        retiredSessionFactories.add(old);
        Thread.ofVirtual().name("JpaRetire." + name()).start(() -> closeWhenIdle(old));
    }

    private void closeWhenIdle(SessionFactory old) {
        final long start = System.nanoTime();
        final long minWait = retireMinWait().toNanos();
        final long maxWait = retireMaxWait().toNanos();
        int inUse = -1;
        try {
            while (retiredSessionFactories.contains(old)) {
                long waited = System.nanoTime() - start;
                if (waited >= maxWait) {
                    break;
                }
                if (waited >= minWait) {
                    inUse = activeConnections(old);
                    if (inUse == 0) {
                        break;
                    }
                }
                Thread.sleep(RETIRE_POLL_MILLIS);
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
        if (!closeRetired(old)) {
            return; // shutdown() closed it
        }
        if (inUse > 0) {
            logger.warn("the jpa SessionFactory replaced by a reload is closed after {}, {} of its connections were still in use", retireMaxWait(), inUse);
        } else {
            logger.info("the jpa SessionFactory replaced by a reload is closed");
        }
    }

    /**
     * @return false if it was closed already
     */
    private boolean closeRetired(SessionFactory old) {
        if (!retiredSessionFactories.remove(old)) {
            return false;
        }
        try {
            old.close();
        } catch (RuntimeException ex) {
            logger.warn("failed to close the jpa SessionFactory replaced by a reload", ex);
        }
        return true;
    }

    /**
     * REF284-R3C1: the connections of the pool of a SessionFactory that are in use
     *
     * @param sf a SessionFactory
     * @return how many connections are in use, -1 when it is not known (the pool is not HikariCP)
     */
    protected int activeConnections(SessionFactory sf) {
        try {
            ConnectionProvider provider = sf.unwrap(SessionFactoryImplementor.class).getServiceRegistry().getService(ConnectionProvider.class);
            if (provider != null && provider.isUnwrappableAs(HikariDataSource.class)) {
                HikariPoolMXBean pool = provider.unwrap(HikariDataSource.class).getHikariPoolMXBean();
                return pool == null ? 0 : pool.getActiveConnections(); // no pool yet: it has not given any connection
            }
        } catch (RuntimeException ex) {
            // not known: not a SessionFactory of Hibernate, or it is closed
        }
        return -1;
    }

    /**
     * REF284-R3C1: a SessionFactory that a reload replaced is not closed before this time, even when none of its connections is in use: an EntityManager that was taken from it just before the reload gets its
     * connection within this time
     *
     * @return 5 seconds
     */
    protected Duration retireMinWait() {
        return Duration.ofSeconds(5);
    }

    /**
     * REF284-R3C1: a SessionFactory that a reload replaced is closed after this time even when some of its connections are still in use, or when that is not known (the pool is not HikariCP)
     *
     * @return 120 seconds, the default time limit of a task of the business executor ({@code nio.server.BizExecutor.TaskTimeoutSeconds})
     */
    protected Duration retireMaxWait() {
        return Duration.ofSeconds(120);
    }

    @Override
    public void shutdown() {
        for (SessionFactory retired : List.copyOf(retiredSessionFactories)) { // REF284-R3C1: the ones that a reload replaced are not waited for any more
            closeRetired(retired);
        }
        if (sessionFactory != null) {
            System.out.println(Thread.currentThread().getName() + ": shutdown DB.SessionFactory");
            try {
                sessionFactory.close();
                sessionFactory = null;
            } catch (Exception ex) {
                ex.printStackTrace(System.err);
            }
        }
    }

    public SessionFactory getSessionFactory() {
        return sessionFactory;
    }

    @Override
    public EntityManager em() {
        return sessionFactory.createEntityManager();
    }

}
