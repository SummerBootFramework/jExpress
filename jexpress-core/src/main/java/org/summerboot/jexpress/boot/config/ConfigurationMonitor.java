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
package org.summerboot.jexpress.boot.config;

import org.apache.commons.io.monitor.FileAlterationListener;
import org.apache.commons.io.monitor.FileAlterationMonitor;
import org.apache.commons.io.monitor.FileAlterationObserver;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.summerboot.jexpress.boot.BackOffice;
import org.summerboot.jexpress.boot.BootConstants;
import org.summerboot.jexpress.boot.lifecycle.app.ShutdownCoordinator;
import org.summerboot.jexpress.integration.HealthMonitor;

import java.io.File;
import java.io.IOException;
import java.nio.file.ClosedWatchServiceException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

import static java.nio.file.StandardWatchEventKinds.ENTRY_CREATE;
import static java.nio.file.StandardWatchEventKinds.ENTRY_DELETE;
import static java.nio.file.StandardWatchEventKinds.ENTRY_MODIFY;
import static java.nio.file.StandardWatchEventKinds.OVERFLOW;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class ConfigurationMonitor implements FileAlterationListener {

    protected static final Logger log = LogManager.getLogger(ConfigurationMonitor.class.getName());

    public static final ConfigurationMonitor cfgMonitor = new ConfigurationMonitor();

    protected volatile boolean running;
    protected Map<File, Runnable> cfgUpdateTasks;
    protected FileAlterationMonitor monitor;
    protected volatile WatchService watchService; // REF284-R3M1: what start() watches, stop() closes it
    private volatile boolean stopped;

    protected ConfigurationMonitor() {
    }

    private static final String PAUSE_LOCK_CODE = BootConstants.PAUSE_LOCK_CODE_VIA_FILE;

    public void start() throws Exception {
        if (monitor != null) {
            monitor.start();
        }
    }

    /**
     * REF284-R3M1: ends the watcher of {@link #start(Path, long, Map)} (it waited for the next event until the JVM halted, on a thread of the BackOffice executor: the shutdown of the executor waited for it). The
     * shutdown of the process calls it first: no config file is reloaded while the process shuts down.
     */
    public void stop() throws Exception {
        WatchService service = watchService;
        if (service != null) {
            stopped = true;
            watchService = null;
            service.close();
        }
        if (monitor != null) {
            monitor.stop();
        }
    }

    public static void main(String[] args) throws IOException, InterruptedException {
        Path path = Paths.get("D:\\temp");
        ConfigurationMonitor.cfgMonitor.start(path, 5000L, null);
    }

    /**
     * REF284-NM3: what the last reload of a file saw of it. An event is a change when the file is not in this state any more: a second event of the same
     * write, and the event of a write that the reload did itself ({@link #ignoreOwnWrite(File)}), are not. A touch is a change (the time). The content is
     * a part of the state because the time of a file is not exact (a file system keeps it in units of 2 s, 1 s, or the tick of the clock, up to 16 ms): two
     * writes of the same length that follow each other have the same time. It is read for the config files only, they are small.
     */
    record FileState(FileTime lastModified, String contentDigest) {

        static FileState of(Path file) {
            try {
                FileTime lastModified = Files.getLastModifiedTime(file);
                byte[] content = Files.readAllBytes(file);
                return new FileState(lastModified, HexFormat.of().formatHex(sha256().digest(content)));
            } catch (IOException ex) {
                return null; // the file is gone, or it can not be read now
            }
        }

        private static MessageDigest sha256() {
            try {
                return MessageDigest.getInstance("SHA-256");
            } catch (NoSuchAlgorithmException ex) {
                throw new IllegalStateException("SHA-256 is a part of every Java platform", ex);
            }
        }
    }

    private final Map<Path, FileState> loaded = new ConcurrentHashMap<>();

    /**
     * Watches the folder of the config files, and the pause file, on a thread of the BackOffice executor.
     *
     * @param throttleMillis REF284-NM3: the time that a config file has to be quiet before it is reloaded (it was the time after a reload in which the events of the file were dropped)
     */
    public void start(Path folderPath, long throttleMillis, Map<File, Runnable> cfgUpdateTasks) throws IOException, InterruptedException {
        WatchService watchService = prepare(folderPath, cfgUpdateTasks);
        BackOffice.execute(() -> watch(watchService, folderPath, throttleMillis));
        ShutdownCoordinator.JVM.register(ShutdownCoordinator.Phase.ANNOUNCE, "ConfigurationMonitor", timeLeftMillis -> stop());
    }

    /**
     * everything that {@link #start(Path, long, Map)} does except running the loop: it is run by the thread of the BackOffice executor there
     */
    WatchService prepare(Path folderPath, Map<File, Runnable> cfgUpdateTasks) throws IOException {
        this.cfgUpdateTasks = cfgUpdateTasks;
        initPauseStatus(folderPath);
        rememberLoadedFiles();
        WatchService service = register(folderPath);
        stopped = false;
        watchService = service;
        return service;
    }

    protected WatchService register(Path folderPath) throws IOException {
        WatchService watchService = FileSystems.getDefault().newWatchService();
        try {
            folderPath.register(watchService, ENTRY_CREATE, ENTRY_DELETE, ENTRY_MODIFY);
        } catch (IOException | RuntimeException ex) {
            watchService.close();
            throw ex;
        }
        return watchService;
    }

    /**
     * REF284-NM3: the loop of the watcher thread, it ends when the service is closed, when the thread is interrupted, or when the folder can not be watched any more, and it says so.
     * <ul>
     * <li>No exception ends it: a listener, a reload task, or the pause of the service can throw, it is logged and the watcher goes on (it was the end of the hot reload of every config
     * and of the pause file, without a log, until the next restart).</li>
     * <li>The events of a config file are collected until the file has been quiet for {@code quietMillis}, then the file is reloaded once, with what it has by then. An editor, cp
     * and kubectl cp truncate the file and then write it: they send two events, the first was reloaded at once (the file was empty, or it was not complete) and the second was
     * dropped by the throttle, so the service stayed with the wrong settings until the next change.</li>
     * <li>The pause file is not a config: its events are handled at once.</li>
     * <li>When the events overflow (a burst that the operating system could not hold) the config files are compared with what was loaded, and the pause file is read again.</li>
     * </ul>
     */
    protected void watch(WatchService watchService, Path folderPath, long quietMillis) {
        final long quietNanos = TimeUnit.MILLISECONDS.toNanos(Math.max(0L, quietMillis));
        final Map<Path, Long> pending = new LinkedHashMap<>(); // the file -> System.nanoTime() of its last event
        log.debug(() -> "watching " + folderPath + ", a config file is reloaded " + quietMillis + " ms after its last change");
        while (true) {
            WatchKey key;
            try {
                key = pending.isEmpty() ? watchService.take() : watchService.poll(untilFirstIsDue(pending, quietNanos), TimeUnit.NANOSECONDS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                log.warn("The watcher of " + folderPath + " was interrupted: the config files and the pause file are not watched any more");
                return;
            } catch (ClosedWatchServiceException ex) {
                if (stopped) { // REF284-R3M1: stop(), the process shuts down
                    log.info("The watcher of " + folderPath + " stopped");
                } else {
                    log.warn("The watcher of " + folderPath + " was closed: the config files and the pause file are not watched any more");
                }
                return;
            } catch (RuntimeException ex) {
                log.error("The watcher of " + folderPath + " failed: the config files and the pause file are not watched any more", ex);
                return;
            }
            if (key != null) {
                collect(key, folderPath, pending);
                if (!key.reset()) {
                    log.error("The folder " + folderPath + " can not be watched any more: the config files and the pause file are not watched any more");
                    return;
                }
            }
            reloadQuietFiles(pending, quietNanos);
        }
    }

    private static long untilFirstIsDue(Map<Path, Long> pending, long quietNanos) {
        final long now = System.nanoTime();
        long first = Long.MAX_VALUE;
        for (long lastEvent : pending.values()) {
            first = Math.min(first, quietNanos - (now - lastEvent));
        }
        return Math.max(0L, first);
    }

    void collect(WatchKey key, Path folderPath, Map<Path, Long> pending) {
        final long now = System.nanoTime();
        for (WatchEvent<?> event : key.pollEvents()) {
            WatchEvent.Kind<?> kind = event.kind();
            try {
                if (kind == OVERFLOW) { // the context of the event is null: the events that were lost are not known
                    log.warn("Events of " + folderPath + " were lost: the config files are compared with what was loaded, the pause file is read again");
                    initPauseStatus(folderPath);
                    for (Path changed : findChangedConfigFiles()) {
                        pending.put(changed, now);
                    }
                    continue;
                }
                Path filePath = (Path) event.context();
                File file = new File(folderPath.toString(), filePath.toString()).getAbsoluteFile();
                Path fullPath = file.toPath();

                if (kind == ENTRY_MODIFY) {
                    if (!isPauseFile(file) && Files.isRegularFile(fullPath)) {
                        pending.put(fullPath, now);
                    }
                } else if (kind == ENTRY_CREATE) {
                    if (Files.isRegularFile(fullPath)) {
                        onFileCreate(file);
                    } else if (Files.isDirectory(fullPath)) {
                        onDirectoryCreate(file);
                    }
                } else if (kind == ENTRY_DELETE) {
                    if (Files.isDirectory(fullPath)) {
                        onDirectoryDelete(file);
                    } else {// Files.isRegularFile(fullPath) not working for deleted files
                        onFileDelete(file);
                    }
                }
            } catch (Throwable ex) {
                log.error("Failed to handle " + kind + " " + event.context() + " in " + folderPath, ex);
            }
        }
    }

    private void reloadQuietFiles(Map<Path, Long> pending, long quietNanos) {
        if (pending.isEmpty()) {
            return;
        }
        final long now = System.nanoTime();
        List<Path> quiet = new ArrayList<>();
        for (Map.Entry<Path, Long> e : pending.entrySet()) {
            if (now - e.getValue() >= quietNanos) {
                quiet.add(e.getKey());
            }
        }
        for (Path file : quiet) {
            pending.remove(file);
            reload(file);
        }
    }

    private void reload(Path fullPath) {
        File file = fullPath.toFile();
        if (!hasTask(file)) { // a file that is not a config: it is only logged, its content is not read
            try {
                onFileChange(file);
            } catch (Throwable ex) {
                log.error("Failed to handle the change of " + fullPath + ", the watcher goes on", ex);
            }
            return;
        }
        FileState state = FileState.of(fullPath);
        if (state == null && !Files.exists(fullPath)) {
            log.debug(() -> "skipped, the file is gone: " + fullPath);
            return;
        }
        if (state != null) {
            if (state.equals(loaded.get(fullPath))) {
                return; // the event of the same version again, or of the write that a reload did
            }
            loaded.put(fullPath, state);
        } // else the file is there and can not be read now (another program has it): the reload reports it, as it did, and the next change is tried again
        try {
            onFileChange(file);
        } catch (Throwable ex) {
            log.error("Failed to reload " + fullPath + ", the watcher goes on", ex);
        }
    }

    private boolean hasTask(File file) {
        Map<File, Runnable> tasks = cfgUpdateTasks;
        return tasks != null && tasks.get(file.getAbsoluteFile()) != null;
    }

    private void rememberLoadedFiles() {
        Map<File, Runnable> tasks = cfgUpdateTasks;
        if (tasks != null) {
            for (File configFile : tasks.keySet()) {
                Path path = configFile.getAbsoluteFile().toPath();
                FileState state = FileState.of(path);
                if (state != null) {
                    loaded.put(path, state);
                }
            }
        }
    }

    /**
     * @return the config files that are not as they were when they were loaded
     */
    List<Path> findChangedConfigFiles() {
        List<Path> changed = new ArrayList<>();
        Map<File, Runnable> tasks = cfgUpdateTasks;
        if (tasks != null) {
            for (File configFile : tasks.keySet()) {
                Path path = configFile.getAbsoluteFile().toPath();
                FileState state = FileState.of(path);
                if (state != null && !state.equals(loaded.get(path))) {
                    changed.add(path);
                }
            }
        }
        return changed;
    }

    /**
     * REF284-NM3: the reload of a config file rewrites the file when it has a DEC() password to encrypt. Call it after the write: that write is a part of the version that the
     * reload loads, it is not a change to load again (it was dropped by the throttle, when the reload was quick). A change by somebody else, before or after, is still one.
     */
    public void ignoreOwnWrite(File file) {
        Path path = file.getAbsoluteFile().toPath();
        FileState state = FileState.of(path);
        if (state != null) {
            loaded.put(path, state);
        }
    }

    protected void initPauseStatus(Path folderPath) {
        File folder = folderPath.toFile();
        File pauseFile = Paths.get(folder.getAbsolutePath(), BootConstants.FILE_PAUSE).toFile();
        boolean pause = pauseFile.exists();
        String cause;
        if (pause) {
            cause = "File detected";
        } else {
            cause = "File not detected";
        }
        HealthMonitor.pauseService(pause, PAUSE_LOCK_CODE, cause, pauseFile.getAbsolutePath());
    }

    private boolean isPauseFile(File file) {
        return BootConstants.FILE_PAUSE.equals(file.getName());
    }

    @Override
    public void onStart(FileAlterationObserver fao) {
        //log.trace(() -> "start " + fao.getDirectory());
    }

    @Override
    public void onStop(FileAlterationObserver fao) {
        //log.trace(() -> "stop " + fao.getDirectory());
    }

    @Override
    public void onDirectoryCreate(File file) {
        log.info(() -> "dir.new " + file.getAbsoluteFile());
    }

    @Override
    public void onDirectoryChange(File file) {
        //log.info(() -> "dir.mod " + file.getAbsoluteFile());
    }

    @Override
    public void onDirectoryDelete(File file) {
        log.info(() -> "dir.del " + file.getAbsoluteFile());
    }

    @Override
    public void onFileCreate(File file) {
        if (!isPauseFile(file)) {
            return;
        }
        log.info(() -> "new " + file.getAbsoluteFile());
        HealthMonitor.pauseService(true, PAUSE_LOCK_CODE, "File created", file.getAbsolutePath());
    }

    @Override
    public void onFileDelete(File file) {
        if (!isPauseFile(file)) {
            return;
        }
        log.info(() -> "del " + file.getAbsoluteFile());
        HealthMonitor.pauseService(false, PAUSE_LOCK_CODE, "File deleted", file.getAbsolutePath());
    }

    @Override
    public void onFileChange(File file) {
        if (isPauseFile(file)) {
            return;
        }
        log.info(() -> "mod " + file.getAbsoluteFile());
        // decouple business logic from framework logic
        // bad example: if(file.equals(AppConstant.CFG_PATH_EMAIL)){...} 
        Map<File, Runnable> tasks = cfgUpdateTasks; // REF284-NM3: null when the monitor is started without tasks
        Runnable task = tasks == null ? null : tasks.get(file.getAbsoluteFile());
        if (task != null) {
            task.run();
        }
    }
}
