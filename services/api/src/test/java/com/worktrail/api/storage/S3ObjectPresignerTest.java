package com.worktrail.api.storage;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class S3ObjectPresignerTest {

    @Test
    void buildsAttachmentDispositionForAsciiFilename() {
        assertEquals("attachment; filename=\"evidence.zip\"; filename*=UTF-8''evidence.zip",
                S3ObjectPresigner.contentDisposition("evidence.zip"));
    }

    @Test
    void encodesNonAsciiFilenameForDownload() {
        String header = S3ObjectPresigner.contentDisposition("义乌风险图部署文档归集.zip");

        assertTrue(header.startsWith("attachment; filename=\""));
        assertTrue(header.contains("filename*=UTF-8''%E4%B9%89%E4%B9%8C"));
        assertTrue(header.contains(".zip"));
        assertFalse(header.contains("\r"));
        assertFalse(header.contains("\n"));
    }

    @Test
    void stripsHeaderInjectionCharacters() {
        String header = S3ObjectPresigner.contentDisposition("a\r\nb.zip");

        assertFalse(header.contains("\r"));
        assertFalse(header.contains("\n"));
    }
}
