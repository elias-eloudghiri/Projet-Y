package com.example.back.story.pdf;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringWriter;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.imageio.ImageIO;
import org.apache.pdfbox.contentstream.PDFStreamEngine;
import org.apache.pdfbox.contentstream.operator.DrawObject;
import org.apache.pdfbox.contentstream.operator.Operator;
import org.apache.pdfbox.contentstream.operator.state.Concatenate;
import org.apache.pdfbox.contentstream.operator.state.Restore;
import org.apache.pdfbox.contentstream.operator.state.Save;
import org.apache.pdfbox.contentstream.operator.state.SetGraphicsStateParameters;
import org.apache.pdfbox.contentstream.operator.state.SetMatrix;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDFontDescriptor;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.apache.pdfbox.util.Matrix;

/**
 * Reads the real layout of a PDF: its text lines (position, font, size) and its images (position,
 * content). Knows nothing of the story convention.
 */
final class PdfLayoutReader {

    /** Two glyphs whose baselines are this close (pt) are on the same line. */
    private static final float SAME_LINE_TOLERANCE = 1.5f;

    record Page(int number, float width, float height) {}

    /**
     * A text line, trailing and leading spaces left out of its extent.
     *
     * @param y baseline, from the top of the page
     * @param x0 left edge of the first visible glyph
     * @param x1 right edge of the last visible glyph
     * @param font dominant font of the visible glyphs, without subset prefix
     * @param size dominant font size of the visible glyphs, in pt
     * @param boldTimes whether every visible glyph is in a bold font of the Times family
     * @param minSize smallest font size of the visible glyphs
     * @param maxSize largest font size of the visible glyphs
     */
    record Line(
            int page,
            float y,
            float x0,
            float x1,
            String text,
            String font,
            float size,
            boolean boldTimes,
            float minSize,
            float maxSize) {

        float center() {
            return (x0 + x1) / 2;
        }
    }

    /**
     * An image drawn on a page.
     *
     * @param top top edge, from the top of the page
     * @param hash digest of the image stream: the same image drawn twice has the same hash
     * @param data encoded image (JPEG kept as is, anything else as PNG), or null if unreadable
     */
    record Image(
            int page,
            float x,
            float top,
            float width,
            float height,
            String hash,
            byte[] data,
            String extension,
            int pixelWidth,
            int pixelHeight) {}

    record Layout(List<Page> pages, List<Line> lines, List<Image> images) {}

    Layout read(PDDocument document) throws IOException {
        List<Page> pages = new ArrayList<>();
        int number = 0;
        for (PDPage page : document.getPages()) {
            number++;
            PDRectangle box = page.getMediaBox();
            pages.add(new Page(number, box.getWidth(), box.getHeight()));
        }
        LineCollector collector = new LineCollector();
        collector.setSortByPosition(true);
        collector.writeText(document, new StringWriter());

        List<Image> images = new ArrayList<>();
        Map<COSBase, Image> decoded = new HashMap<>();
        number = 0;
        for (PDPage page : document.getPages()) {
            number++;
            new ImageCollector(number, page.getMediaBox().getHeight(), images, decoded)
                    .processPage(page);
        }
        return new Layout(pages, collector.lines, images);
    }

    /** Groups the glyphs given by PDFTextStripper into lines. */
    private static final class LineCollector extends PDFTextStripper {

        private final List<Line> lines = new ArrayList<>();
        private final List<TextPosition> current = new ArrayList<>();
        private int currentPage;

        @Override
        protected void writeString(String text, List<TextPosition> positions) {
            for (TextPosition position : positions) {
                if (!current.isEmpty()
                        && (currentPage != getCurrentPageNo()
                                || Math.abs(current.getFirst().getYDirAdj() - position.getYDirAdj())
                                        > SAME_LINE_TOLERANCE)) {
                    flush();
                }
                currentPage = getCurrentPageNo();
                current.add(position);
            }
        }

        @Override
        protected void endPage(PDPage page) throws IOException {
            flush();
            super.endPage(page);
        }

        private void flush() {
            if (current.isEmpty()) {
                return;
            }
            List<TextPosition> glyphs = new ArrayList<>(current);
            current.clear();
            glyphs.sort((a, b) -> Float.compare(a.getXDirAdj(), b.getXDirAdj()));
            StringBuilder text = new StringBuilder();
            Map<String, Integer> fonts = new HashMap<>();
            Map<Float, Integer> sizes = new HashMap<>();
            float x0 = Float.NaN;
            float x1 = Float.NaN;
            float minSize = Float.MAX_VALUE;
            float maxSize = 0;
            boolean boldTimes = true;
            TextPosition previous = null;
            for (TextPosition glyph : glyphs) {
                String unicode = glyph.getUnicode();
                if (unicode == null) {
                    continue;
                }
                boolean visible = !unicode.isBlank();
                // Word-processor PDFs draw their spaces; others only leave a gap.
                if (previous != null
                        && visible
                        && !previous.getUnicode().isBlank()
                        && glyph.getXDirAdj() - (previous.getXDirAdj() + previous.getWidthDirAdj())
                                > 0.25f * glyph.getFontSizeInPt()) {
                    text.append(' ');
                }
                text.append(unicode);
                previous = glyph;
                if (!visible) {
                    continue;
                }
                if (Float.isNaN(x0)) {
                    x0 = glyph.getXDirAdj();
                }
                x1 = glyph.getXDirAdj() + glyph.getWidthDirAdj();
                float size = Math.round(glyph.getFontSizeInPt() * 100) / 100f;
                minSize = Math.min(minSize, size);
                maxSize = Math.max(maxSize, size);
                sizes.merge(size, unicode.length(), Integer::sum);
                fonts.merge(baseName(glyph.getFont()), unicode.length(), Integer::sum);
                boldTimes &= isBoldTimes(glyph.getFont());
            }
            if (Float.isNaN(x0)) {
                return; // blank line
            }
            TextPosition first = glyphs.getFirst();
            lines.add(
                    new Line(
                            currentPage,
                            first.getYDirAdj(),
                            x0,
                            x1,
                            normalizeSpaces(text.toString()),
                            dominant(fonts),
                            dominant(sizes),
                            boldTimes,
                            minSize,
                            maxSize));
        }
    }

    /** Records each image drawn, with its position given by the current transformation matrix. */
    private static final class ImageCollector extends PDFStreamEngine {

        private final int page;
        private final float pageHeight;
        private final List<Image> images;
        private final Map<COSBase, Image> decoded;

        ImageCollector(
                int page, float pageHeight, List<Image> images, Map<COSBase, Image> decoded) {
            this.page = page;
            this.pageHeight = pageHeight;
            this.images = images;
            this.decoded = decoded;
            addOperator(new Concatenate(this));
            addOperator(new Save(this));
            addOperator(new Restore(this));
            addOperator(new SetMatrix(this));
            addOperator(new SetGraphicsStateParameters(this));
            addOperator(
                    new DrawObject(this) {
                        @Override
                        public void process(Operator operator, List<COSBase> operands)
                                throws IOException {
                            if (!operands.isEmpty()
                                    && operands.getFirst() instanceof COSName name
                                    && getResources().getXObject(name)
                                            instanceof PDImageXObject image) {
                                record(image);
                            } else {
                                super.process(operator, operands);
                            }
                        }
                    });
        }

        private void record(PDImageXObject image) throws IOException {
            Matrix m = getGraphicsState().getCurrentTransformationMatrix();
            // Unit square transformed by the matrix: its bounding box on the page.
            float[] xs = {
                m.getTranslateX(),
                m.getTranslateX() + m.getValue(0, 0),
                m.getTranslateX() + m.getValue(1, 0),
                m.getTranslateX() + m.getValue(0, 0) + m.getValue(1, 0)
            };
            float[] ys = {
                m.getTranslateY(),
                m.getTranslateY() + m.getValue(0, 1),
                m.getTranslateY() + m.getValue(1, 1),
                m.getTranslateY() + m.getValue(0, 1) + m.getValue(1, 1)
            };
            float left = min(xs);
            float bottom = min(ys);
            float width = max(xs) - left;
            float height = max(ys) - bottom;
            Image content = decoded.get(image.getCOSObject());
            if (content == null) {
                content = decode(image);
                decoded.put(image.getCOSObject(), content);
            }
            images.add(
                    new Image(
                            page,
                            left,
                            pageHeight - (bottom + height),
                            width,
                            height,
                            content.hash(),
                            content.data(),
                            content.extension(),
                            content.pixelWidth(),
                            content.pixelHeight()));
        }

        private static Image decode(PDImageXObject image) throws IOException {
            byte[] raw;
            try (InputStream in = image.getCOSObject().createRawInputStream()) {
                raw = in.readAllBytes();
            }
            String hash = sha256(raw);
            byte[] data = null;
            String extension = null;
            try {
                if ("jpg".equals(image.getSuffix())) {
                    try (InputStream in =
                            image.getStream()
                                    .createInputStream(List.of(COSName.DCT_DECODE.getName()))) {
                        data = in.readAllBytes();
                    }
                    extension = "jpg";
                } else {
                    BufferedImage picture = image.getImage();
                    ByteArrayOutputStream png = new ByteArrayOutputStream();
                    if (picture != null && ImageIO.write(picture, "png", png)) {
                        data = png.toByteArray();
                        extension = "png";
                    }
                }
            } catch (IOException | RuntimeException e) {
                data = null; // reported as an unreadable image if it belongs to the content
            }
            return new Image(
                    0, 0, 0, 0, 0, hash, data, extension, image.getWidth(), image.getHeight());
        }
    }

    static String baseName(PDFont font) {
        String name = font == null || font.getName() == null ? "" : font.getName();
        int plus = name.indexOf('+');
        // Subset prefix: six capital letters then "+".
        return plus == 6 ? name.substring(plus + 1) : name;
    }

    /** Times New Roman, Times-Bold, TimesNewRomanPS-BoldMT… in bold. */
    static boolean isBoldTimes(PDFont font) {
        String name = baseName(font).toLowerCase(Locale.ROOT).replaceAll("[^a-z]", "");
        if (!name.startsWith("times")) {
            return false;
        }
        if (name.contains("bold")) {
            return true;
        }
        PDFontDescriptor descriptor = font.getFontDescriptor();
        return descriptor != null
                && (descriptor.isForceBold() || descriptor.getFontWeight() >= 700);
    }

    private static String normalizeSpaces(String text) {
        return text.replace('\u00A0', ' ')
                .replace('\u202F', ' ')
                .replace('\u2007', ' ')
                .replaceAll("\\s+", " ")
                .strip();
    }

    private static <T> T dominant(Map<T, Integer> counts) {
        return counts.entrySet().stream().max(Map.Entry.comparingByValue()).orElseThrow().getKey();
    }

    private static float min(float[] values) {
        float result = values[0];
        for (float v : values) {
            result = Math.min(result, v);
        }
        return result;
    }

    private static float max(float[] values) {
        float result = values[0];
        for (float v : values) {
            result = Math.max(result, v);
        }
        return result;
    }

    private static String sha256(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
