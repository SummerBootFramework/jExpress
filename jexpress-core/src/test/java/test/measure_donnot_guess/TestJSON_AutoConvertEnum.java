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

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import com.fasterxml.jackson.core.JsonProcessingException;
import org.summerboot.jexpress.util.lang.BeanUtil;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;

import java.util.Map;

import static org.testng.Assert.assertEquals;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class TestJSON_AutoConvertEnum {

    public TestJSON_AutoConvertEnum() {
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

    /**
     * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
     */
    public enum MyEnum {
        EnumName1("enum value1"),
        EnumName2("enum value2");

        private final String value;

        private MyEnum(final String description) {
            this.value = description;
        }

        @JsonValue
        final String value() {
            return this.value;
        }

        private static final Map<String, MyEnum> NameMap = Map.of("EnumName1", EnumName1,
                "EnumName2", EnumName2);
        private static final Map<String, MyEnum> ValueMap = Map.of("enum value1", EnumName1,
                "enum value2", EnumName2);

        @JsonCreator
        public static MyEnum forValue(String value) {
            //return NameMap.get(value);//by Name
            return ValueMap.get(value);//by value
        }
    }

    @Test
    public void testAutoConvertEnum() throws JsonProcessingException {
        String toJson = BeanUtil.toJson(MyEnum.EnumName1);
        System.out.println(toJson);
        assertEquals(toJson, "\"enum value1\"");

        //MyEnum me = BeanUtil.fromJson(MyEnum.class, "\"EnumName1\"");
        MyEnum me = BeanUtil.fromJson(toJson, MyEnum.class);
        System.out.println(me);
        assertEquals(me, MyEnum.EnumName1);
    }

}
