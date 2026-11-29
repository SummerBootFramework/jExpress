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

package test.util;


import org.summerboot.jexpress.api.common.Err;
import org.summerboot.jexpress.api.common.ServiceError;
import org.summerboot.jexpress.util.format.ServiceErrorSanitizer;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class ServiceErrorSanitizerTest {

    @Test
    public void deepClone_returnsNull_whenSourceIsNull() {
        ServiceError cloned = ServiceErrorSanitizer.deepClone(null, true, ServiceErrorSanitizer.ERR_FIELD_ALL);
        Assert.assertNull(cloned);
    }

    @Test
    public void deepClone_skipsErrors_whenBitmapIsZero() {
        ServiceError source = buildSource();

        ServiceError cloned = ServiceErrorSanitizer.deepClone(source, true, 0);

        Assert.assertNotNull(cloned);
        Assert.assertEquals(cloned.getRef(), source.getRef());
        Assert.assertNull(cloned.getErrors());
        Assert.assertEquals(cloned.getAdditionalField("top"), "value");
    }

    @Test
    public void deepClone_copiesArbitraryErrorFieldCombinations_byBitmap() {
        ServiceError source = buildSource();
        Err sourceErr = source.getErrors().getFirst();

        int bitmap = ServiceErrorSanitizer.ERR_FIELD_ERROR_CODE
                | ServiceErrorSanitizer.ERR_FIELD_ERROR_DESC
                | ServiceErrorSanitizer.ERR_FIELD_INTERNAL_INFO;
        ServiceError cloned = ServiceErrorSanitizer.deepClone(source, false, bitmap);
        Err clonedErr = cloned.getErrors().getFirst();

        Assert.assertEquals(clonedErr.getErrorCode(), sourceErr.getErrorCode());
        Assert.assertNull(clonedErr.getErrorTag());
        Assert.assertEquals(clonedErr.getErrorDesc(), sourceErr.getErrorDesc());
        Assert.assertNull(clonedErr.getCause());
        Assert.assertEquals(clonedErr.getInternalInfo(), sourceErr.getInternalInfo());
    }

    @Test
    public void deepClone_copiesAllErrorFields_whenBitmapIsAll() {
        ServiceError source = buildSource();
        Err sourceErr = source.getErrors().getFirst();

        ServiceError cloned = ServiceErrorSanitizer.deepClone(source, false, ServiceErrorSanitizer.ERR_FIELD_ALL);
        Err clonedErr = cloned.getErrors().getFirst();

        Assert.assertEquals(clonedErr.getErrorCode(), sourceErr.getErrorCode());
        Assert.assertEquals(clonedErr.getErrorTag(), sourceErr.getErrorTag());
        Assert.assertEquals(clonedErr.getErrorDesc(), sourceErr.getErrorDesc());
        Assert.assertEquals(clonedErr.getCause(), sourceErr.getCause());
        Assert.assertEquals(clonedErr.getInternalInfo(), sourceErr.getInternalInfo());
    }

    @Test
    public void deepClone_copiesAdditionalFields_withDeepContainerCopy_whenFlagsEnabled() {
        ServiceError source = buildSource();
        Err sourceErr = source.getErrors().getFirst();

        ServiceError cloned = ServiceErrorSanitizer.deepClone(source, true, ServiceErrorSanitizer.ERR_FIELD_ALL);
        Err clonedErr = cloned.getErrors().getFirst();

        Assert.assertNotSame(cloned, source);
        Assert.assertNotSame(cloned.getErrors(), source.getErrors());
        Assert.assertNotSame(clonedErr, sourceErr);

        Assert.assertEquals(cloned.getAdditionalField("top"), "value");
        Assert.assertEquals(clonedErr.getAdditionalField("errorTop"), "errorValue");

        @SuppressWarnings("unchecked")
        Map<String, Object> sourceNested = (Map<String, Object>) source.getAdditionalField("nested");
        @SuppressWarnings("unchecked")
        Map<String, Object> clonedNested = (Map<String, Object>) cloned.getAdditionalField("nested");
        Assert.assertNotSame(clonedNested, sourceNested);

        @SuppressWarnings("unchecked")
        List<String> sourceList = (List<String>) sourceNested.get("list");
        @SuppressWarnings("unchecked")
        List<String> clonedList = (List<String>) clonedNested.get("list");
        Assert.assertNotSame(clonedList, sourceList);

        Object[] sourceArray = (Object[]) sourceNested.get("array");
        Object[] clonedArray = (Object[]) clonedNested.get("array");
        Assert.assertNotSame(clonedArray, sourceArray);

        sourceList.add("mutated");
        Assert.assertEquals(clonedList.size(), 2, "mutating source list should not affect clone");
    }

    @Test
    public void deepClone_omitsAdditionalFields_whenFlagsDisabled() {
        ServiceError source = buildSource();

        ServiceError cloned = ServiceErrorSanitizer.deepClone(source, false, ServiceErrorSanitizer.ERR_FIELD_ALL & ~ServiceErrorSanitizer.ERR_FIELD_ADDITIONAL_FIELDS);

        Assert.assertTrue(cloned.getAdditionalFields().isEmpty());
        Assert.assertFalse(cloned.getErrors().isEmpty());
        Assert.assertTrue(cloned.getErrors().getFirst().getAdditionalFields().isEmpty());
    }

    private ServiceError buildSource() {
        RuntimeException cause = new RuntimeException("boom");
        Map<String, Object> internalInfo = new LinkedHashMap<>();
        internalInfo.put("k", "v");

        Err err = new Err();
        err.setErrorCode("55");
        err.setErrorTag("TicketImageInspector");
        err.setErrorDesc("io.grpc.StatusRuntimeException: UNAVAILABLE: io exception");
        err.setCause(cause);
        err.setInternalInfo(internalInfo);
        err.adAdditionalField("errorTop", "errorValue");

        ServiceError source = new ServiceError("220450-HealthMonitor");
        source.setErrors(new ArrayList<>(List.of(err)));
        source.adAdditionalField("top", "value");

        Map<String, Object> nested = new LinkedHashMap<>();
        nested.put("list", new ArrayList<>(List.of("a", "b")));
        nested.put("array", new Object[]{"x", 1});
        source.adAdditionalField("nested", nested);

        return source;
    }
}
