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

package test.config.guice;

import com.google.inject.AbstractModule;
import com.google.inject.Guice;
import com.google.inject.Injector;
import com.google.inject.Key;
import com.google.inject.Module;
import com.google.inject.Provider;
import com.google.inject.name.Names;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;

import static org.testng.Assert.assertEquals;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class GuideTest {

    public GuideTest() {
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
    public void testGuice() {
        Module myModule = new AbstractModule() {
            @Override
            protected void configure() {
                bind(Color.class).annotatedWith(Names.named("1stFoo")).toProvider(new Provider<Color>() {
                    @Override
                    public Color get() {
                        return new Color("1st");
                    }
                });
                bind(Color.class).annotatedWith(Names.named("2ndFoo")).toProvider(new Provider<Color>() {
                    @Override
                    public Color get() {
                        return new Color("2nd");
                    }
                });
            }
        };

        Injector injector = Guice.createInjector(myModule);

        /*
        @Inject @Named("1stFoo")
        Color c1;
        @Inject @Named("2ndFoo")
        Color c2;
         */
        Color c1 = injector.getInstance(Key.get(Color.class, Names.named("1stFoo")));
        Color c2 = injector.getInstance(Key.get(Color.class, Names.named("2ndFoo")));
        //Color c3 = injector.getInstance(Key.get(Color.class, Names.named("3rddFoo")));//[Guice/MissingImplementation]: No implementation for Color annotated with @Named("3rddFoo") was bound.
        System.out.println("c1=" + c1.getValue() + ", c2=" + c2.getValue());
        assertEquals(c1.getValue(), "1st");
        assertEquals(c2.getValue(), "2nd");
    }
}
