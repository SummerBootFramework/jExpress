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

import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;

import static org.testng.Assert.assertEquals;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class TestRegexReplaceJsonFields {

    public TestRegexReplaceJsonFields() {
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

    static String JSON_TARGET = "{\n"
            + "  \"ticketReference\" : {\n"
            + "    \"CDC\" : 15320,\n"
            + "    \"serialNumber\" : ********,\n"
            + "    \"productID\" : 96\n"
            + "  },\n"
            + "  \"requestType\" : \"CASHOUT\",\n"
            + "  \"showPrizeDetails\" : true,\n"
            + "  \"ticketFROApproved\" : false,\n"
            + "   \"payoutConfirmation\" : true,\n"
            + "  \"payoutAmount\" : 5200,\n"
            + "  \"entryMode\" : \"BARCODE\",\n"
            + "  \"payoutMethod\" : \"CASH\"\n"
            + "}";

    static String JSON_SRC1 = "{\n"
            + "  \"ticketReference\" : {\n"
            + "    \"CDC\" : 15320,\n"
            + "    \"serialNumber\" : 27068972,\n"
            + "    \"productID\" : 96\n"
            + "  },\n"
            + "  \"requestType\" : \"CASHOUT\",\n"
            + "  \"showPrizeDetails\" : true,\n"
            + "  \"ticketFROApproved\" : false,\n"
            + "   \"payoutConfirmation\" : true,\n"
            + "  \"payoutAmount\" : 5200,\n"
            + "  \"entryMode\" : \"BARCODE\",\n"
            + "  \"payoutMethod\" : \"CASH\"\n"
            + "}";

    static String JSON_SRC2 = "{\n"
            + "  \"ticketReference\" : {\n"
            + "    \"CDC\" : 15320,\n"
            + "    \"serialNumber\": 27068972,\n"
            + "    \"productID\" : 96\n"
            + "  },\n"
            + "  \"requestType\" : \"CASHOUT\",\n"
            + "  \"showPrizeDetails\" : true,\n"
            + "  \"ticketFROApproved\" : false,\n"
            + "   \"payoutConfirmation\" : true,\n"
            + "  \"payoutAmount\" : 5200,\n"
            + "  \"entryMode\" : \"BARCODE\",\n"
            + "  \"payoutMethod\" : \"CASH\"\n"
            + "}";

    static String JSON_SRC3 = "{\n"
            + "  \"ticketReference\" : {\n"
            + "    \"CDC\" : 15320,\n"
            + "    \"serialNumber\" :27068972,\n"
            + "    \"productID\" : 96\n"
            + "  },\n"
            + "  \"requestType\" : \"CASHOUT\",\n"
            + "  \"showPrizeDetails\" : true,\n"
            + "  \"ticketFROApproved\" : false,\n"
            + "   \"payoutConfirmation\" : true,\n"
            + "  \"payoutAmount\" : 5200,\n"
            + "  \"entryMode\" : \"BARCODE\",\n"
            + "  \"payoutMethod\" : \"CASH\"\n"
            + "}";
    static String JSON_SRC4 = "{\n"
            + "  \"ticketReference\" : {\n"
            + "    \"CDC\" : 15320,\n"
            + "    \"serialNumber\":27068972,\n"
            + "    \"productID\" : 96\n"
            + "  },\n"
            + "  \"requestType\" : \"CASHOUT\",\n"
            + "  \"showPrizeDetails\" : true,\n"
            + "  \"ticketFROApproved\" : false,\n"
            + "   \"payoutConfirmation\" : true,\n"
            + "  \"payoutAmount\" : 5200,\n"
            + "  \"entryMode\" : \"BARCODE\",\n"
            + "  \"payoutMethod\" : \"CASH\"\n"
            + "}";

    static String JSON_SRC5 = "{\n"
            + "  \"ticketReference\" : {\n"
            + "    \"CDC\" : 15320,\n"
            + "    \"serialNumber\"   :    27068972,\n"
            + "    \"productID\" : 96\n"
            + "  },\n"
            + "  \"requestType\" : \"CASHOUT\",\n"
            + "  \"showPrizeDetails\" : true,\n"
            + "  \"ticketFROApproved\" : false,\n"
            + "   \"payoutConfirmation\" : true,\n"
            + "  \"payoutAmount\" : 5200,\n"
            + "  \"entryMode\" : \"BARCODE\",\n"
            + "  \"payoutMethod\" : \"CASH\"\n"
            + "}";

    @Test
    public void testRegexReplaceJson() {
        String[] jsons = {JSON_SRC1, JSON_SRC2, JSON_SRC3, JSON_SRC4, JSON_SRC5};
        for (String json : jsons) {
            String dest = json.replaceAll("\"serialNumber\"\\s*:\\s*[0-9]*", "\"serialNumber\" : ********");
            System.out.println(dest);
            assertEquals(dest, JSON_TARGET);
        }
    }
}
