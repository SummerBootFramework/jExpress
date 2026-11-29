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

import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.RenderDestination;
import org.summerboot.jexpress.api.common.SessionContext;
import org.summerboot.jexpress.integration.pdf.PdfBuilder;
import org.summerboot.jexpress.integration.pdf.PdfBuilderConfig;
import org.summerboot.jexpress.integration.pdf.ProtectionSpec;
import org.summerboot.jexpress.util.io.FileUtil;
import org.summerboot.jexpress.util.lang.BeanUtil;
import org.testng.annotations.Test;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;

import static org.testng.Assert.assertEquals;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class PDFTest {
    @Test
    public void testProtectionSpec() {
        ProtectionSpec spec = ProtectionSpec.PROTECTED;
        String json = BeanUtil.toJson(spec, true, false);
        System.out.println(json);

        ProtectionSpec spec2 = ProtectionSpec.init(json);
        String json2 = BeanUtil.toJson(spec2, true, false);
        System.out.println(json2);

        assertEquals(json, json2);
    }

    @Test
    public void testBuildPDF() throws IOException {
        File fontDir = new File("src/test/resources/templates/fonts").getAbsoluteFile();
        File fontDir2 = new File("C:\\Windows\\Fonts").getAbsoluteFile();
        File fontCacheDir = null;//new File("src/test/resources/templates/fontCache").getAbsoluteFile();
        File htmlTemplateDir = new File("src/test/resources/templates").getAbsoluteFile();
        File htmlFile = new File("src/test/resources/templates/page.html");
        File htmlFile2 = new File("src/test/resources/templates/invoice_20200523.html");
        System.out.println("htmlTemplateDir: " + htmlTemplateDir.getAbsolutePath());
        System.out.println("fontDir: " + fontDir.getAbsolutePath());
        //System.out.println("fontCacheDir: " + fontCacheDir.getAbsolutePath());
        System.out.println("htmlFile: " + htmlFile.getAbsolutePath());
        PdfBuilder pdfBuilder = PdfBuilder.init(htmlTemplateDir, fontDir, fontCacheDir);

        String htmlContent = Files.readString(htmlFile.toPath());
        String htmlContent2 = Files.readString(htmlFile2.toPath());
        PdfBuilderConfig cfg = PdfBuilderConfig.buildProtectedConfig();
        cfg.setOwnerPwd("admin123");
        //cfg.setUserPwd("user123");
        cfg.setProtectionSpec(ProtectionSpec.PROTECTED);
        cfg.getDocInfo().setProducer("prudcer");
        SessionContext ctx = SessionContext.build(2);
        byte[] pdf;


        byte[] pdf1 = pdfBuilder.htmlToPdf("11", htmlContent, cfg, 5, ctx);
        pdf = pdfBuilder.htmlToPdf("12", htmlContent, cfg, ctx);
        pdf = pdfBuilder.htmlToPdf("21", htmlContent2, cfg, 5, ctx);
        pdf = pdfBuilder.htmlToPdf("22", htmlContent2, cfg, ctx);

        /*requirement.setAgnet(PDFRequirement.Agnet.iText);
        txId = "113";
        pdf = PdfBuilder.html2PDF(txId, htmlContent, isSinglePage, extraSpace, requirement, null, ctx);
        txId = "114";
        pdf = PdfBuilder.html2PDF(txId, htmlContent2, requirement, null, ctx);*/

        float imageDPI = 300f;
        String imageFormat = "png";
        for (ImageType imageType : ImageType.values()) {
            for (RenderDestination renderDestination : RenderDestination.values()) {
                List<byte[]> imagePages = pdfBuilder.pdf2Images("22", pdf, cfg.getUserPwd(), imageType, imageDPI, imageFormat, renderDestination, ctx);
            }
        }
    }

    // @Test
    public void testFile() throws IOException {
        File srcFile = new File("run/a.rar").getAbsoluteFile();
        File base64File = new File("c:/temp/a.base64").getAbsoluteFile();
        File targetFile = new File("c:/temp/a2.rar").getAbsoluteFile();
        System.out.println(srcFile.getAbsolutePath());
        System.out.println(base64File.getAbsolutePath());
        System.out.println(targetFile.getAbsolutePath());

        //toBase64(srcFile, base64File, 8192);
        FileUtil.fromBase64(base64File, targetFile);
    }

    @Test
    public void testPDFVersion() {
        PdfBuilderConfig cfg = new PdfBuilderConfig();

        // Basic mappings to nearest allowed PDF versions
        cfg.setPdfVersion(0.9f);
        assertEquals("" + cfg.getPdfVersion(), "" + 1.0f);

        cfg.setPdfVersion(1.0f);
        assertEquals("" + cfg.getPdfVersion(), "" + 1.0f);

        cfg.setPdfVersion(1.04f);
        assertEquals("" + cfg.getPdfVersion(), "" + 1.0f);

        cfg.setPdfVersion(1.06f);
        assertEquals(cfg.getPdfVersion(), 1.1f, 0.00001f);

        cfg.setPdfVersion(1.45f); // equidistant between 1.4 and 1.5 -> lower (1.4) per implementation
        assertEquals("" + cfg.getPdfVersion(), "" + 1.5f);

        cfg.setPdfVersion(1.55f); // equidistant between 1.5 and 1.6 -> lower (1.5)
        assertEquals("" + cfg.getPdfVersion(), "" + 1.5f);

        cfg.setPdfVersion(1.8f);
        assertEquals("" + cfg.getPdfVersion(), "" + 1.7f);

        cfg.setPdfVersion(2.1f);
        assertEquals("" + cfg.getPdfVersion(), "" + 2.0f);

        // NaN should be ignored (no change)
        cfg.setPdfVersion(1.2f);
        assertEquals("" + cfg.getPdfVersion(), "" + 1.2f);
        cfg.setPdfVersion(Float.NaN);
        assertEquals("" + cfg.getPdfVersion(), "" + 1.2f);
    }

    public static void main(String[] args) throws IOException {
        //FileUtil.toBase64(new File("c:/workspace/a.rar"), new File("c:/workspace/a.base64"), 8191);
        FileUtil.fromBase64(new File("c:/workspace/a.txt"), new File("c:/workspace/a12.rar"));
    }
}
