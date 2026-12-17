package com.caizhitong.module.support;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;

import java.io.IOException;

public final class PdfTestUtils {
    private PdfTestUtils() {
    }

    public record Parsed(int pages, String text) {
    }

    public static Parsed parse(byte[] pdf) throws IOException {
        try (PDDocument d = Loader.loadPDF(pdf)) {
            return new Parsed(d.getNumberOfPages(), new PDFTextStripper().getText(d));
        }
    }
}
