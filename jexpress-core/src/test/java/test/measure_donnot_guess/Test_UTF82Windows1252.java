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

package test.measure_donnot_guess;

import org.testng.annotations.Test;

import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

import static org.testng.Assert.assertEquals;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class Test_UTF82Windows1252 {

    static final String w1252_p1 = "//French String Text File\n"
            + "//\n"
            + "// à â æ ç é è ê ë ï î ô ù û ü ÿ  ' « »\n"
            + "// À Â Æ Ç É È Ê Ë Ï Î Ô Ù Û Ü Ÿ  ' « »\n";
    static final String w1252_p2 = "//French String Text File\n"
            + "//\n"
            + "// à â æ ç é è ê ë ï î ô ù û ü ÿ  ' « »\n"
            + "// À Â Æ Ç É È Ê Ë Ï Î Ô Ù Û Ü Ÿ  ' « »\n";

    public static void testFile() throws IOException {
        Path path = Paths.get("src/test/frenchstrings.txt").toAbsolutePath();
        System.out.println("read from " + path);
        List<String> contents = Files.readAllLines(path, Charset.forName("Windows-1252"));
        StringBuilder sb = new StringBuilder();
        for (String fs : contents) {
            sb.append(fs).append("\n");
            String converted1252 = convertTo(fs, "Windows-1252");
            sb.append(converted1252).append("\n");
        }
        String content = sb.toString();
        //String converted1252 = convert(content, null, "Windows-1252");
        //System.out.println(content);
        path = Paths.get("src/test/frenchstrings_converted.txt").toAbsolutePath();
        System.out.println("save to " + path);
        Files.write(path, content.getBytes());

    }

    public static void testFile_UTF8() throws IOException {
        Path path = Paths.get("src/test/frenchstrings_utf8.txt").toAbsolutePath();
        System.out.println("read from " + path);
        List<String> contents = Files.readAllLines(path, StandardCharsets.UTF_8);
        StringBuilder sb = new StringBuilder();
        for (String fs : contents) {
            sb.append(fs).append("\n");
            String converted1252 = convertTo(fs, "Windows-1252");
            sb.append(converted1252).append("\n");
        }
        String content = sb.toString();
        //String converted1252 = convert(content, null, "Windows-1252");
        //System.out.println(content);
        path = Paths.get("src/test/frenchstrings_utf8_converted.txt").toAbsolutePath();
        System.out.println("save to " + path);
        Files.write(path, content.getBytes());

    }

    public static void testString() throws IOException {
        String converted1252 = convertTo(w1252_p2, "Windows-1252");
        Path path = Paths.get("src/test/frenchstrings_string_converted.txt").toAbsolutePath();
        System.out.println("save to " + path);
        Files.write(path, converted1252.getBytes());

        int groupSize = 10000;
        ExecutorService service = Executors.newCachedThreadPool();
        final CyclicBarrier cb = new CyclicBarrier(groupSize, () -> {
            System.out.println("\n\nEveryone is here, let's go ..." + System.currentTimeMillis() + "\n");
        });
        for (int i = 0; i < groupSize; i++) {
            service.execute(() -> {
                try {
                    cb.await();
                    long start = System.currentTimeMillis();
                    String converted12521 = convertTo(w1252_p2, "Windows-1252");
                    long end = System.currentTimeMillis();
                    System.out.println("cost=" + ((end - start)));
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                } catch (Exception ex) {
                    Logger.getLogger(Test_UTF82Windows1252.class.getName()).log(Level.SEVERE, null, ex);
                }
            });
        }
        service.shutdown();
        while (!service.isTerminated()) {
            try {
                TimeUnit.SECONDS.sleep(1);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        }

    }

    //@Test
    public void testFrench() throws UnsupportedEncodingException {
        //-Dfile.encoding=UTF-8
        String expectedStr = "Horatiu Divizia Fantasticèéçà";
        String actualStr = convertTo(expectedStr, "Windows-1252");
        System.out.println("Charset.defaultCharset()=" + Charset.defaultCharset());
        System.out.println(expectedStr);
        System.out.println(actualStr);
    }

    public static String convertTo(String value, String targetCharsetName) throws UnsupportedEncodingException {
        return new String(value.getBytes(targetCharsetName), targetCharsetName);
    }

    @Test
    public void testStringEncoding() throws UnsupportedEncodingException, NoSuchFieldException, IllegalArgumentException, IllegalAccessException {
        test("Windows-1252");
        test("UTF-8");
    }

    /**
     * https://r12a.github.io/app-encodings/
     *
     * @param defaultCharset
     * @throws UnsupportedEncodingException
     * @throws NoSuchFieldException
     * @throws IllegalArgumentException
     * @throws IllegalAccessException
     */
    public static void test(String defaultCharset) throws UnsupportedEncodingException, NoSuchFieldException, IllegalArgumentException, IllegalAccessException {
        // Trick: -Dfile.encoding=UTF-8 or code below:
        // This way you are going to trick JVM which would think that charset is not set
        // and make it to set it again to UTF-8, on runtime!
        System.setProperty("file.encoding", defaultCharset);
//disabled since JDK17        Field charset = Charset.class.getDeclaredField("defaultCharset");
//        charset.setAccessible(true);
//        charset.set(null, null);
        System.out.println("\n\nCharset.defaultCharset()=" + Charset.defaultCharset());

        final String target = "ü";
        // 1. src = windows-1252
        int a = 252;
        byte[] win1252Byte = {(byte) a};
        byte[] utf8Bytes = {(byte) 195, (byte) 188};

        String s1252 = new String(win1252Byte, "Windows-1252");
        byte[] win1252ByteFrom1252str = s1252.getBytes("Windows-1252");
        byte[] utf8BytesFrom1252str = s1252.getBytes("UTF-8");

        System.out.println("\n");
        System.out.println("target=" + target);
        /*
        bytes [c3 bc] or [195, 188] or [-61, -68] will be shown as below:
        "ü" - when display decode with UTF-8 
        "Ã¼" - when display decode with windows-1252/latin1
         */
        System.out.println("s1252 " + s1252);
        System.out.println("win1252ByteFrom1252str.length " + (win1252ByteFrom1252str.length));
        System.out.println("win1252ByteFrom1252str " + (win1252ByteFrom1252str[0] & 255));
        System.out.println("win1252ByteFrom1252str " + Arrays.toString(win1252ByteFrom1252str));

        System.out.println("utf8BytesFrom1252str.length " + (utf8BytesFrom1252str.length));
        System.out.println("utf8BytesFrom1252str " + (utf8BytesFrom1252str[0] & 255) + " " + (utf8BytesFrom1252str[1] & 255));
        System.out.println("utf8BytesFrom1252str " + Arrays.toString(utf8BytesFrom1252str));

        assertEquals(s1252, target, target);
        assertEquals(win1252ByteFrom1252str.length, 1, "win1252ByteFrom1252str.length=1");
        assertEquals(win1252ByteFrom1252str[0], -4, "win1252ByteFrom1252str=252[-4]");
        assertEquals(win1252ByteFrom1252str[0] & 255, 252, "win1252ByteFrom1252str=252[-4]");

        assertEquals(utf8BytesFrom1252str.length, 2, "utf8BytesFrom1252str.length=2");
        assertEquals(utf8BytesFrom1252str[0], -61, "utf8BytesFrom1252str[0]=195[-61][c3]");
        assertEquals(utf8BytesFrom1252str[0] & 255, 195, "utf8BytesFrom1252str[0]=195[-61][c3]");
        assertEquals(utf8BytesFrom1252str[1], -68, "utf8BytesFrom1252str[1]=188[-68][bc]");
        assertEquals(utf8BytesFrom1252str[1] & 255, 188, "utf8BytesFrom1252str[1]=188[-68][bc]");

        // 2. src = UTF-8
        String sUtf = new String(utf8Bytes, "UTF-8");
        byte[] utf8BytesFromUtf8str = sUtf.getBytes("UTF-8");
        byte[] win1252BytesFromUtf8str = sUtf.getBytes("Windows-1252");

        System.out.println("");
        System.out.println("sUtf " + sUtf);
        System.out.println("utf8BytesFromUtf8str.length " + (utf8BytesFromUtf8str.length));
        System.out.println("utf8BytesFromUtf8str " + (utf8BytesFromUtf8str[0] & 255) + " " + (utf8BytesFromUtf8str[1] & 255));
        System.out.println("utf8BytesFromUtf8str " + Arrays.toString(utf8BytesFromUtf8str));

        System.out.println("win1252BytesFromUtf8str " + (win1252BytesFromUtf8str.length));
        System.out.println("win1252BytesFromUtf8str " + (win1252BytesFromUtf8str[0] & 255));
        System.out.println("win1252BytesFromUtf8str " + Arrays.toString(win1252BytesFromUtf8str));

        assertEquals(sUtf, target, target);
        assertEquals(utf8BytesFromUtf8str.length, utf8BytesFrom1252str.length, "utf8BytesFromUtf8str=utf8BytesFrom1252str");
        assertEquals(utf8BytesFromUtf8str[0], utf8BytesFrom1252str[0], "utf8BytesFromUtf8str=utf8BytesFrom1252str");
        assertEquals(utf8BytesFromUtf8str[1], utf8BytesFrom1252str[1], "utf8BytesFromUtf8str=utf8BytesFrom1252str");

        assertEquals(win1252BytesFromUtf8str.length, win1252ByteFrom1252str.length, "utf8BytesFromUtf8str=win1252ByteFrom1252str");
        assertEquals(win1252BytesFromUtf8str[0], win1252ByteFrom1252str[0], "utf8BytesFromUtf8str=win1252ByteFrom1252str");
    }
}
