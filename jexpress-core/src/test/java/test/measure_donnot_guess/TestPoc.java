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

import io.netty.util.CharsetUtil;
import org.apache.commons.lang3.StringUtils;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.text.ParseException;
import java.util.Arrays;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.testng.Assert.assertTrue;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class TestPoc {

    public TestPoc() {
    }

    // TODO add test methods here.
    // The methods must be annotated with annotation @Test. For example:
    //
    // @Test
    // public void hello() {}
    @BeforeClass
    public static void setUpClass() throws Exception {
    }

    @AfterClass
    public static void tearDownClass() throws Exception {
    }

    @BeforeMethod
    public void setUpMethod() throws Exception {
    }

    @AfterMethod
    public void tearDownMethod() throws Exception {
    }

    @Test
    public void testEncoding() {
        String content = "中文简体";
        byte[] utf8 = content.getBytes(CharsetUtil.UTF_8);
        byte[] en = content.getBytes();

        System.out.println(testEncoding_BytesToHex(utf8));
        System.out.println(testEncoding_BytesToHex(en));
    }

    private static String testEncoding_BytesToHex(byte[] hashInBytes) {

        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < hashInBytes.length; i++) {
            sb.append(Integer.toString((hashInBytes[i] & 0xff) + 0x100, 16).substring(1));
        }
        return sb.toString();
    }

    @Test
    public void testString2Array() {
        String v = null;
        String[] a;
        try {
            a = Arrays.stream(v.split(","))
                    .map(String::trim)
                    .toArray(String[]::new);
            System.out.println(v + "=" + Arrays.toString(a));
            assertTrue(false);
        } catch (NullPointerException ex) {
            System.out.println(v + "=" + ex);
        }

        v = "";
        a = Arrays.stream(v.split(","))
                .map(String::trim)
                .toArray(String[]::new);
        System.out.println(v + "=" + Arrays.toString(a));

        v = "  ";
        a = Arrays.stream(v.split(","))
                .map(String::trim)
                .toArray(String[]::new);
        System.out.println(v + "=" + Arrays.toString(a));
    }

    public static void main(String[] args) throws ParseException {
        String salePrice = "$3,456.78";
        Number a = NumberFormat.getCurrencyInstance(Locale.CANADA).parse(salePrice);
        BigDecimal b = BigDecimal.valueOf(a.doubleValue());
        System.out.println(b);
    }

    @Test
    public void testGetParenthesesValue() {
        String example = "ENC(((encrypted_username)))";
        Pattern p = Pattern.compile("\\((.*?)\\)");

        Matcher m = p.matcher(example);
        if (m.find()) {
            System.out.println(m.group(1));
        } else {
            System.out.println("not found");
        }

        System.out.println("paree2=" + StringUtils.substringBetween(example, "(", ")"));
        System.out.println("paree3=" + example.substring(example.indexOf("(") + 1, example.lastIndexOf(")")));

        example = "(safas";
        //System.out.println("paree4=" + example.substring(example.indexOf("(")+1,example.lastIndexOf(")")));

        example = "safas)";
        System.out.println("paree5=" + example.substring(example.indexOf("(") + 1, example.lastIndexOf(")")));

        example = "safas))";
        System.out.println("paree6=" + example.substring(example.indexOf("(") + 1, example.lastIndexOf(")")));
    }

}
