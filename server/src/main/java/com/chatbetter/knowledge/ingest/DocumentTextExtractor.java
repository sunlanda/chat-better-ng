package com.chatbetter.knowledge.ingest;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.hwpf.HWPFDocument;
import org.apache.poi.hwpf.extractor.WordExtractor;
import org.apache.poi.xwpf.usermodel.IBodyElement;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

@Component
public class DocumentTextExtractor {

    public ExtractedText extract(byte[] bytes, String fileName) {
        String extension = extensionOf(fileName);
        try {
            return switch (extension) {
                case "pdf" -> extractPdf(bytes);
                case "docx" -> extractDocx(bytes);
                case "doc" -> extractDoc(bytes);
                case "txt", "md", "markdown" -> new ExtractedText(decodeText(bytes), 0);
                default -> throw new DocumentParseException("不支持的文件类型: " + extension);
            };
        } catch (DocumentParseException e) {
            throw e;
        } catch (InvalidPasswordException e) {
            throw new DocumentParseException("PDF 已加密，无法读取。请上传未加密的 PDF。", e);
        } catch (Exception e) {
            throw new DocumentParseException("解析文档失败: " + e.getMessage(), e);
        }
    }

    public static boolean isSupported(String fileName) {
        String ext = extensionOf(fileName);
        return ext.equals("pdf") || ext.equals("doc") || ext.equals("docx")
                || ext.equals("txt") || ext.equals("md") || ext.equals("markdown");
    }

    public static String extensionOf(String fileName) {
        if (fileName == null) {
            return "";
        }
        int dot = fileName.lastIndexOf('.');
        if (dot < 0 || dot == fileName.length() - 1) {
            return "";
        }
        return fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private ExtractedText extractPdf(byte[] bytes) throws Exception {
        try (PDDocument document = Loader.loadPDF(bytes)) {
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            StringBuilder text = new StringBuilder();
            int pages = document.getNumberOfPages();
            for (int i = 1; i <= pages; i++) {
                stripper.setStartPage(i);
                stripper.setEndPage(i);
                text.append("\n[[PAGE:").append(i).append("]]\n");
                text.append(stripper.getText(document));
            }
            return new ExtractedText(text.toString(), pages);
        }
    }

    private ExtractedText extractDocx(byte[] bytes) throws Exception {
        try (XWPFDocument document = new XWPFDocument(new ByteArrayInputStream(bytes))) {
            StringBuilder text = new StringBuilder();
            for (IBodyElement element : document.getBodyElements()) {
                if (element instanceof XWPFParagraph paragraph) {
                    String value = paragraph.getText();
                    if (value == null || value.isBlank()) {
                        text.append('\n');
                        continue;
                    }
                    String style = paragraph.getStyle();
                    boolean heading = style != null && (style.toLowerCase(Locale.ROOT).startsWith("heading")
                            || style.contains("标题") || style.matches("[1-6]"));
                    if (heading) {
                        text.append("\n# ").append(value.trim()).append('\n');
                    } else {
                        text.append(value.trim()).append('\n');
                    }
                } else if (element instanceof XWPFTable table) {
                    for (XWPFTableRow row : table.getRows()) {
                        StringBuilder rowText = new StringBuilder();
                        for (XWPFTableCell cell : row.getTableCells()) {
                            if (rowText.length() > 0) {
                                rowText.append(" | ");
                            }
                            rowText.append(cell.getText() == null ? "" : cell.getText().trim());
                        }
                        if (rowText.length() > 0) {
                            text.append(rowText).append('\n');
                        }
                    }
                    text.append('\n');
                }
            }
            return new ExtractedText(text.toString(), 0);
        }
    }

    @SuppressWarnings("deprecation")
    private ExtractedText extractDoc(byte[] bytes) throws Exception {
        try (HWPFDocument document = new HWPFDocument(new ByteArrayInputStream(bytes));
             WordExtractor extractor = new WordExtractor(document)) {
            return new ExtractedText(extractor.getText(), 0);
        }
    }

    private String decodeText(byte[] bytes) {
        String utf8 = new String(bytes, StandardCharsets.UTF_8);
        long replacementCount = utf8.chars().filter(ch -> ch == '\uFFFD').count();
        if (replacementCount > Math.max(2, utf8.length() / 200)) {
            try {
                return new String(bytes, Charset.forName("GB18030"));
            } catch (Exception ignored) {
                return utf8;
            }
        }
        return utf8;
    }
}
