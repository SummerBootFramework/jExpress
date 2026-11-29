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

import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.function.Function;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class BuildJsonRequestUtil {

    //    public static final Gson GsonDefault = new Gson();
//    public static final Gson GsonPretty = new GsonBuilder()
//            .setPrettyPrinting()
//            .create();
//    public static final Gson GsonSerializeNulls = new GsonBuilder()
//            .serializeNulls()
//            .create();
//    public static final Gson GsonPrettySerializeNulls = new GsonBuilder()
//            .setPrettyPrinting()
//            .serializeNulls()
//            .create();
    private static final ObjectMapper JacksonMapper = new ObjectMapper();

    public static void compareGson_Jackson(Class objclass, boolean useLargeText, Function<String, Object> createDomainObject) throws InterruptedException {
        /*String jsonField = useLargeText ? LargeText_76kb : "SHOP11";
        Object reqObj = createDomainObject.apply(jsonField);
        String jsonText = GsonPrettySerializeNulls.toJson(reqObj);
        String className = objclass.getSimpleName() + (useLargeText ? " large " : " small ");
        System.out.println("compareGson_Jackson = " + jsonText);
        int[] loads = {10, 100, 500, 1000, 5000, 10000, 20000};
        long start, cost, memoryBefore, memoryCost;
        com.sun.management.ThreadMXBean b = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        long selfId = Thread.currentThread().getId();
        for (int max : loads) {
            // 1a. GsonDefault.Serialization
            memoryBefore = b.getThreadAllocatedBytes(selfId);
            start = System.currentTimeMillis();
            for (int i = 0; i < max; i++) {
                reqObj = createDomainObject.apply(jsonField + 1);
                GsonDefault.toJson(reqObj);
            }
            cost = System.currentTimeMillis() - start;
            memoryCost = b.getThreadAllocatedBytes(selfId) - memoryBefore;
            System.out.println("\n\n" + className + max + " in " + cost + "ms" + " - 1a. GsonDefault.Serialization, memoryCost = " + memoryCost);

            // 1b. GsonDefault.Deserialization
            memoryBefore = b.getThreadAllocatedBytes(selfId);
            start = System.currentTimeMillis();
            for (int i = 0; i < max; i++) {
                GsonDefault.fromJson(jsonText, objclass);
            }
            cost = System.currentTimeMillis() - start;
            memoryCost = b.getThreadAllocatedBytes(selfId) - memoryBefore;
            System.out.println(className + max + " in " + cost + "ms" + " - 1b. GsonDefault.Deserialization, memoryCost = " + memoryCost);

            // 2a. GsonPretty.Serialization
            memoryBefore = b.getThreadAllocatedBytes(selfId);
            start = System.currentTimeMillis();
            for (int i = 0; i < max; i++) {
                reqObj = createDomainObject.apply(jsonField + 1);
                GsonPretty.toJson(reqObj);
            }
            cost = System.currentTimeMillis() - start;
            memoryCost = b.getThreadAllocatedBytes(selfId) - memoryBefore;
            System.out.println(className + max + " in " + cost + "ms" + " - 2a. GsonPretty.Serialization, memoryCost = " + memoryCost);

            // 2b. GsonPretty.Deserialization
            memoryBefore = b.getThreadAllocatedBytes(selfId);
            start = System.currentTimeMillis();
            for (int i = 0; i < max; i++) {
                GsonPretty.fromJson(jsonText, objclass);
            }
            cost = System.currentTimeMillis() - start;
            memoryCost = b.getThreadAllocatedBytes(selfId) - memoryBefore;
            System.out.println(className + max + " in " + cost + "ms" + " - 2b. GsonPretty.Deserialization, memoryCost = " + memoryCost);

            // 3a. GsonPrettySerializeNulls.Serialization
            memoryBefore = b.getThreadAllocatedBytes(selfId);
            start = System.currentTimeMillis();
            for (int i = 0; i < max; i++) {
                reqObj = createDomainObject.apply(jsonField + 1);
                GsonPrettySerializeNulls.toJson(reqObj);
            }
            cost = System.currentTimeMillis() - start;
            memoryCost = b.getThreadAllocatedBytes(selfId) - memoryBefore;
            System.out.println(className + max + " in " + cost + "ms" + " - 3a. GsonPrettySerializeNulls.Serialization, memoryCost = " + memoryCost);

            // 3b. GsonPrettySerializeNulls.Deserialization
            memoryBefore = b.getThreadAllocatedBytes(selfId);
            start = System.currentTimeMillis();
            for (int i = 0; i < max; i++) {
                GsonPrettySerializeNulls.fromJson(jsonText, objclass);
            }
            cost = System.currentTimeMillis() - start;
            memoryCost = b.getThreadAllocatedBytes(selfId) - memoryBefore;
            System.out.println(className + max + " in " + cost + "ms" + " - 3b. GsonPrettySerializeNulls.Deserialization, memoryCost = " + memoryCost);

            // 4a. GsonSerializeNulls.Serialization
            memoryBefore = b.getThreadAllocatedBytes(selfId);
            start = System.currentTimeMillis();
            for (int i = 0; i < max; i++) {
                reqObj = createDomainObject.apply(jsonField + 1);
                GsonSerializeNulls.toJson(reqObj);
            }
            cost = System.currentTimeMillis() - start;
            memoryCost = b.getThreadAllocatedBytes(selfId) - memoryBefore;
            System.out.println(className + max + " in " + cost + "ms" + " - 4a. SerializeNulls.Serialization, memoryCost = " + memoryCost);

            // 4b. GsonSerializeNulls.Deserialization
            start = System.currentTimeMillis();
            memoryBefore = b.getThreadAllocatedBytes(selfId);
            for (int i = 0; i < max; i++) {
                GsonSerializeNulls.fromJson(jsonText, objclass);
            }
            cost = System.currentTimeMillis() - start;
            memoryCost = b.getThreadAllocatedBytes(selfId) - memoryBefore;
            System.out.println(className + max + " in " + cost + "ms" + " - 4b. SerializeNulls.Deserialization, memoryCost = " + memoryCost);

            // 5a. Jackson.Serialization
            start = System.currentTimeMillis();
            memoryBefore = b.getThreadAllocatedBytes(selfId);
            for (int i = 0; i < max; i++) {
                reqObj = createDomainObject.apply(jsonField + 1);
                JacksonMapper.writeValueAsString(reqObj);
            }
            cost = System.currentTimeMillis() - start;
            memoryCost = b.getThreadAllocatedBytes(selfId) - memoryBefore;
            System.out.println(className + max + " in " + cost + "ms" + " - 5a. Jackson.Serialization, memoryCost = " + memoryCost);

            // 5b. Jackson.Deserialization
            memoryBefore = b.getThreadAllocatedBytes(selfId);
            start = System.currentTimeMillis();
            for (int i = 0; i < max; i++) {
                JacksonMapper.readValue(jsonText, objclass);
            }
            cost = System.currentTimeMillis() - start;
            memoryCost = b.getThreadAllocatedBytes(selfId) - memoryBefore;
            System.out.println(className + max + " in " + cost + "ms" + " - 5b. Jackson.Deserialization, memoryCost = " + memoryCost);

            TimeUnit.MILLISECONDS.sleep(10);
        }*/
    }

    public static String LargeText_76kb = "iVBORw0KGgoAAAANSUhEUgAAAcIAAAHCCAIAAADzel4SAAAOe0lEQVR42u3bQZLjOAwEQP//094f\n"
            + "zIajKaEKzLrDLRFAUpf+fEVE5A/5OAIREYyKiGBURASjIiIY/X7+mf/5LbVq1aq9oBajatWqVYtR\n"
            + "tWrVqsWoWrVq1WJUG9SqVYtRjKpVq1YtRtWqVasWo2rVqlWLUbVq1arFqKNUq1at2mcZPfiHn3ul\n"
            + "iibdlufOKrOD38jse6OpHcQoRjGKUYxiFKMYxShGMYpRjGIUoxjFKEYxilGMYhSjGMUoRjGKUYxi\n"
            + "FKMYxShGMYpRjGIUoxjFKEYxilGMYhSjOxnNbPBt6z3VBZfQO5fZvg+d184KoxjFKEYxilGMYlQw\n"
            + "ilGMYhSjGMUoRjGKUYxiFKMYxShGMYpRjGJUMIpRjGIUoxjFKEYxilGMYhSjGMUoRjFaw+gUHJlv\n"
            + "1IjdPij3XbGNnzIVJ4lRjGIUoxjFKEYxilGMYhSjGMUoRjGKUYxiFKMYxShGMYpRjGIUoxjFKEYx\n"
            + "ilGMYhSjGMUoRjGKUYxiFKMYxShGX2U0c6CnFjiTUSTtnrqpiW28vE82FKMYxShGMYpRjGIUoxjF\n"
            + "KEYxilGMYhSjGMUoRjGKUYxiFKMYxShGMYpRjGIUoxjFKEYxilGMYhSjGMUoRjGKUYyeZbRx3D/r\n"
            + "kknSvi5g9OaL/6f3xShGMYpRjGIUoxjFKEYxilGMYhSjGMUoRjGKUYxiFKMYxShGMYpRjGIUoxjF\n"
            + "KEYxilGMYhSjGMUoRjGKUYxiFKOHGTXQCehMnUYm37dddT4pAvcIoxjFKEYxilGMYhSjGMUoRjGK\n"
            + "UYxiFKMYxShGMYpRjGIUoxjFKEYxilGMYhSjGMUoRjGKUYxiFKMYxShGMYpRjAYx+i1M5sg2vlHm\n"
            + "emdehJlAI/gftRjFKEYxilGMYhSjGMUoRjGKUYxiFKMYxShGMYpRjGIUoxjFKEYxilGMYhSjGMUo\n"
            + "RjGKUYxiFKMYxShGMYpRjGL0MKNTa5b5dzGaf5KZYGVOzr79fW1iMYpRjGIUoxjFKEYxilGMYhSj\n"
            + "GMUoRjGKUYxiFKMYxShGMYpRjGIUoxi1vxjFKEYxilGMYhSjGMUoRrUBoxjFKEavYPS2obxt+Rs7\n"
            + "uO+jIfM0Qp4ZoxjFKEYxilGMYhSjGMUoRjGKUYxiFKMYxShGMYpRjGIUoxjFKEYxilGMYhSjGMUo\n"
            + "RjGKUYxiFKMYxShGMYpRjB5mtHHNvkNpZHTf3228CG+bjcyL4befwihGMYpRjGIUoxjFKEYxilGM\n"
            + "YhSjGMWoVcEoRjGKUYxiFKMYxShGMYpRjGIUoxjFKEYxilGrglGzgVGMYhSjGMXoDkYbf7kR98xL\n"
            + "ZWqRbkvjTIacFUYxilHBKEYxilGMYhSjGMUoRjGKUYxiFKMYxShGMYpRjGIUoxjFKEYxilGMYhSj\n"
            + "GMUoRjGKUYxiFKNGFqMYxegSRqeeqhGsTM4ye3TbxN62Za9NDkYxilGMYhSjGMUoRjGKUYxiFKMY\n"
            + "xShGMYpRjGIUoxjFKEYxilGMYhSjGMUoRjGKUYxiFKMYxShGMYpRjGIUoxhdwiiw8lelEazM9228\n"
            + "+DNleO00MIpRjGIUoxjFKEYxilGMYhSjGMUoRjGKUYxiFKMYxShGMYpRjGIUoxjFKEYxilGMYhSj\n"
            + "GMUoRjGKUYxiFKMYxWgQo5ltuA2sfReS9d7do4oOYhSjGMUoRjGKUSuKUYxiFKMYxageYRSjGMUo\n"
            + "RjGKUYxiFKMYxShGrShGMYpRjGIUo3qEUYxiFKN6hFGMYhSjGMXoYUYbj2NqCRvTeCHtO6vGT5nM\n"
            + "PXrtnDGKUYxiFKMYxShGMYpRjGIUoxjFKEYxilGMYhSjGMUoRjGKUYxiFKMYxShGMYpRjGIUoxjF\n"
            + "KEYxilGMYhSjGMVoEKNTh5W5ZlO/3Lj8t4G176OhsUe/vSBGMYpRjGIUoxjFKEYxilGMYhSjGMUo\n"
            + "RjGKUYxiFKMYxShGMYpRjGIUoxjFKEYxilGMYhSjGMUoRjGKUYxiFKMYfZPRxkytd+MbZS5SY38r\n"
            + "aAjpYOYbYRSjGMUoRjGKUYxiFKMYxShGMYpRjGIUoxjFKEYxilGMYhSjGMUoRjGKUYxiFKMYxShG\n"
            + "MYpRjGIUoxjFKEYxitFnGW1cs8wFbhysfQucOe2ZPWp85teeCqMYxShGMYpRjGIUoxjFKEYxilGM\n"
            + "YhSjGMUoRjGKUYxiFKMYxShGMYpRjGIUoxjFKEYxilGMYhSjGMUoRjGKUYxiNJTRxrMC5TvPPHU9\n"
            + "N145ISeJUYxiFKMYxShGMYpRjGIUoxjFKEYxilGMYhSjGMUoRjGKUYxiFKMYxShGMYpRjGIUoxjF\n"
            + "KEYxilGMYhSjGMUoRl9ltHE49uHeSNJUBxtr93Ww8VMGoxjFKEYxilGMYhSjGMUoRjGKUYxiFKOC\n"
            + "UYxiFKMYxShGMYpRjGIUoxjFKEYxilGMYhSjglGMYhSjGMUoRjGay6iIyMrPAoyKiGBURASjIiIY\n"
            + "FRHBKEZFRDAqIoJRERGMiohgVEREDjPqn/bUqlWrFqNq1apVi1G1atWqxahatWrVYlQb1KpVi1GM\n"
            + "qlWrVi1G1apVqxajatWqVYtRtWrVqsWoo1SrVq3aZxn9S76P5bm/+4nMc888NbKZz5w5sfumfeqZ\n"
            + "D54zRjGKUYxiFKMYxShGMYpRjGIUoxjFKEYxilGMYhSjGMUoRjGKUYxiFKMYxShGMYpRjGIUoxjF\n"
            + "KEYxilGMYhSjGD3MaObI7gPrthXdx7cLKeEz6LW/i1GMYhSjGMUoRjGKUYxiFKMYxShGMYpRjGIU\n"
            + "oxjFKEYxilGMYhSjGMUoRjGKUYxiFKMYxShGMYpRjGIUoxjFKEYPMzqVKWT3rUrmtfEpDHQSPhpC\n"
            + "3gijGMUoRjGKUYxiFKMYxShGMYpRjGIUoxjFKEYxilGMYhSjGMUoRjGKUYxiFKMYxShGMYpRjGIU\n"
            + "oxjFKEYxilGMvspoJiuNQ5n5d/c9c+MV2wjlvo8zjGIUoxjFKEYxilGMYhSjGMUoRjGKUYxiFKMY\n"
            + "xShGMYpRjGIUoxjFKEYxilGMYhSjGMUoRjGKUYxiFKMYxShGMTrJ6L4g2AKHL/DlV13IJYpRjGIU\n"
            + "oxjFKEYxilGMYhSjGMUoRjGKUYxiFKMYxShGMYpRjGIUoxjFKEYxilGMYhSjGMUoRjGKUYwKRjGK\n"
            + "UYweZjRzZKcG67Y3akQ2swuZcOy7CN8bUYxiFKMYxShGMYpRjGIUoxjFKEYxilGMYhSjGMUoRjGK\n"
            + "UYxiFKMYxShGMYpRjGIUoxjFKEYxilGMYhSjGMUoRjF6ltGph24c930kNV45+y4VXQjcX4xiFKMY\n"
            + "xShGMYpRjOoCRjGKUYxiFKMYxagFxihGMYpRjGIUoxjFKEYxqgsYxShGMYpRjGIUoxjFKEYxilGM\n"
            + "YhSjhxnNXNHGkd03drddhFMk7etv4wcWRjGKUYxiFKMYxShGMYpRjGIUoxjFKEYxilGMYhSjGMUo\n"
            + "RjGKUYxiFKMYxShGMYpRjGIUoxjFKEYxilGMYhSjGJ1kFLL5C9y4DI2Tk/nMmVOX+bHy0y9jFKMY\n"
            + "xShGMYpRjGIUoxjFKEYxilGMYhSjGMUoRjGKUYxiFKMYxShGMYpRjGIUoxjFKEYxilGMYhSjGMUo\n"
            + "RjGK0cOMTh1l5i/vo7DxnKc4y9wFOzjiFUYxilGM2kGMYhSjGLWDGNVCjGIUoxjVQoxiFKMYxShG\n"
            + "MYpRO4hRjGIUo3YQoxjFKEYxilEtxChGMYpRjGIUoxjF6GFGG8d93+jsY1TemecKkioIxihGMYpR\n"
            + "jGIUoxjFKEYxilGMCkYxilGMYhSjGMUoRjGKUYxiFKMYxShGMYpRjApGMYpRjGIUoxjFKEYxilGM\n"
            + "Psvo1EE3DuXUG2UO9FT3G2cy8zLL3JSQ98UoRjGKUYxiFKMYxShGMYpRjGIUoxjFKEYxilGMYhSj\n"
            + "GMUoRjGKUYxiFKMYxShGMYpRjGIUoxjFKEYxilGMYhSjVzA6NVi3jTso26cus0eNBGMUoxjFKEYx\n"
            + "ilGMmjqMYhSjGDV1GMWogcYoRjGKUYxiFKMYxShGMYpRU4dRjGIUo6YOoxg10BjFKEYxaqAxilGM\n"
            + "YnSS0cxVuW1kp2hoPI19F/C+i6FicjCKUYxiFKMYxShGMYpRjGIUoxjFKEYxilGMYhSjGMUoRjGK\n"
            + "UYxiFKMYxShGMYpRjGIUoxjFKEYxilGMYhSjGMXoYUYbD7qR4EySXLE3Xzl24R+/jFGMYhSjGMUo\n"
            + "RjGKUYxiFKMYxShGMYpRjGIUoxjFKEYxilGMYhSjGMUoRjGKUYxiFKMYxShGMYpRjGLU6GAUoxg9\n"
            + "zGhmk6Zw/67LPmRd7bvn+bnu//YYGMUoRgWjGMUoRjGKUYxiFKMYxShGMYpRjGIUoxjFKEYxilGM\n"
            + "YhSjGMUoRjGKUYxiFKMYxShGMYpRjGIUoxjFaAujU+Oe2eDM0UFDwklOTV0jlK/9XYxiFKMYxShG\n"
            + "MYpRjGIUoxjFKEYxilGMYhSjGMUoRjGKUYxiFKMYxShGMYpRjGIUoxjFKEYxilGMYhSjGMUoRjF6\n"
            + "mNEFL1zxy/sIzrxEMy+Vxsm53A2MYhSjGMUoRjGKUYxiFKMYxShGMYpRjGIUoxjFKEYxilGMYhSj\n"
            + "GMUoRjGKUYxiFKMYxShGMYpRjGIUoxjFKEYxepjRqdGZSuZwZJ7kZ132vW9mfzM39KdfxihGMYpR\n"
            + "jGIUoxjFKEYxilGMYhSjGMUoRjGKUYxiFKMYxShGMYpRjGIUoxjFKEYxilGMYhSjGMUoRjGKUYxi\n"
            + "FKOvMto4dpmc3TaymZPjrG7+DPrtD2EUo2hwVhjFKEbR4KwwilGMYhSjGMUoRjGKBmeFUYxiFA3O\n"
            + "CqMYxSganBVGMYpRNGAUoxjFKEYx6qwwilGMosFZYfRNRkVEbghGRUQwKiKCURERjIqIYBSjIiIY\n"
            + "FRHBqIgIRkVEMIpREZG/MioiIn/6Z1AREcGoiAhGRUQwKiJyQ/4D0bBWdHtDRIUAAAAASUVORK5C\n"
            + "YII=";

}
