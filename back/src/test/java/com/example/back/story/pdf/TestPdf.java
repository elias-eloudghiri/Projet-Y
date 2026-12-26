package com.example.back.story.pdf;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.image.JPEGFactory;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;

/**
 * Builds story PDFs laid out like a Word export of the convention (docs/convention-pdf.md): names
 * in Times bold 21 pt centred, lines in Helvetica 18 pt centred, transitions in Courier 15 pt at
 * the left margin, title page first. Generated in the tests rather than committed.
 */
public final class TestPdf {

    public static final PDFont TIMES_BOLD = new PDType1Font(Standard14Fonts.FontName.TIMES_BOLD);
    public static final PDFont HELVETICA = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
    public static final PDFont COURIER = new PDType1Font(Standard14Fonts.FontName.COURIER);

    static final float WIDTH = 595.44f;
    static final float HEIGHT = 842.04f;
    static final float LEFT = 71f;
    static final float RIGHT = 529.4f;
    static final float AXIS = (LEFT + RIGHT) / 2;
    static final float TOP = 90f;
    static final float BOTTOM = 760f;
    static final float PARAGRAPH_GAP = 34f;

    private final PDDocument document = new PDDocument();
    private final List<PDPage> pages = new ArrayList<>();
    private PDPageContentStream content;
    private float y;
    private boolean pageNumbers;
    private BufferedImage border;
    private String header;
    private String userPassword;

    private TestPdf() {}

    /** A story whose title page holds a title in Times bold and an image, both ignored. */
    public static TestPdf story() {
        TestPdf pdf = new TestPdf();
        pdf.newPage();
        pdf.centered(TIMES_BOLD, 21, "TITRE DE L'HISTOIRE");
        pdf.image(picture(Color.RED), 100, 60);
        return pdf;
    }

    /** A PDF with pages but no text at all, like a scan. */
    public static byte[] withoutText() {
        TestPdf pdf = new TestPdf();
        pdf.newPage();
        pdf.newPage();
        pdf.image(picture(Color.GRAY), 300, 400);
        return pdf.build();
    }

    /** Starts a new page: the story itself starts on page 2. */
    public TestPdf newPage() {
        close();
        PDPage page = new PDPage(new PDRectangle(WIDTH, HEIGHT));
        document.addPage(page);
        pages.add(page);
        try {
            content = new PDPageContentStream(document, page);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        y = TOP - PARAGRAPH_GAP;
        return this;
    }

    public TestPdf name(String name) {
        return centered(TIMES_BOLD, 21, name);
    }

    /** One paragraph of a line, on one or several lines. */
    public TestPdf line(String... lines) {
        return centered(HELVETICA, 18, lines);
    }

    /** One left-aligned paragraph. */
    public TestPdf transition(String... lines) {
        return left(COURIER, 15, lines);
    }

    public TestPdf centered(PDFont font, float size, String... lines) {
        paragraph(size, lines.length);
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) {
                y += size * 1.32f;
            }
            text(font, size, AXIS - width(font, size, lines[i]) / 2, lines[i]);
        }
        return this;
    }

    public TestPdf left(PDFont font, float size, String... lines) {
        paragraph(size, lines.length);
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) {
                y += size * 1.32f;
            }
            text(font, size, LEFT, lines[i]);
        }
        return this;
    }

    /**
     * A single line filling the whole width: it starts at the left margin and is centred, so its
     * alignment is ambiguous.
     */
    public TestPdf fullWidth(PDFont font, String text) {
        float size = (RIGHT - LEFT) / width(font, 1, text);
        paragraph(size, 1);
        text(font, size, LEFT, text);
        return this;
    }

    /** An image centred in the text, at the current position. */
    public TestPdf image(BufferedImage picture, float width, float height) {
        if (y + height > BOTTOM) {
            newPage();
        }
        y += 10;
        draw(picture, AXIS - width / 2, y, width, height);
        y += height;
        return this;
    }

    public TestPdf image(Color color, float width, float height) {
        return image(picture(color), width, height);
    }

    /** Draws a page number at the bottom of every page. */
    public TestPdf pageNumbers() {
        pageNumbers = true;
        return this;
    }

    /** Draws the same text at the top of every page. */
    public TestPdf header(String text) {
        header = text;
        return this;
    }

    /** Draws the same image at the top left corner of every page, as an artistic border. */
    public TestPdf border() {
        border = picture(Color.BLUE);
        return this;
    }

    public TestPdf protectedBy(String password) {
        userPassword = password;
        return this;
    }

    public byte[] build() {
        close();
        try {
            for (int i = 0; i < pages.size(); i++) {
                if (!pageNumbers && border == null && header == null) {
                    break;
                }
                try (PDPageContentStream extra =
                        new PDPageContentStream(
                                document,
                                pages.get(i),
                                PDPageContentStream.AppendMode.APPEND,
                                false)) {
                    if (pageNumbers) {
                        String number = String.valueOf(i + 1);
                        extra.beginText();
                        extra.setFont(HELVETICA, 15);
                        extra.newLineAtOffset(AXIS - width(HELVETICA, 15, number) / 2, 59);
                        extra.showText(number);
                        extra.endText();
                    }
                    if (header != null) {
                        extra.beginText();
                        extra.setFont(HELVETICA, 12);
                        extra.newLineAtOffset(AXIS - width(HELVETICA, 12, header) / 2, HEIGHT - 50);
                        extra.showText(header);
                        extra.endText();
                    }
                    if (border != null) {
                        PDImageXObject image = LosslessFactory.createFromImage(document, border);
                        extra.drawImage(image, 20, HEIGHT - 60, 40, 40);
                    }
                }
            }
            if (userPassword != null) {
                StandardProtectionPolicy policy =
                        new StandardProtectionPolicy("owner", userPassword, new AccessPermission());
                document.protect(policy);
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            document.save(out);
            document.close();
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static BufferedImage picture(Color color) {
        BufferedImage picture = new BufferedImage(40, 30, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = picture.createGraphics();
        graphics.setColor(color);
        graphics.fillRect(0, 0, 40, 30);
        graphics.dispose();
        return picture;
    }

    private void paragraph(float size, int lineCount) {
        float gap = Math.max(PARAGRAPH_GAP, size * 1.8f);
        if (y + gap + (lineCount - 1) * size * 1.32f > BOTTOM) {
            newPage();
        }
        y += gap;
    }

    private void text(PDFont font, float size, float x, String text) {
        try {
            content.beginText();
            content.setFont(font, size);
            content.newLineAtOffset(x, HEIGHT - y);
            content.showText(text);
            content.endText();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void draw(BufferedImage picture, float x, float top, float width, float height) {
        try {
            PDImageXObject image = JPEGFactory.createFromImage(document, picture);
            content.drawImage(image, x, HEIGHT - top - height, width, height);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static float width(PDFont font, float size, String text) {
        try {
            return font.getStringWidth(text) / 1000 * size;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void close() {
        if (content != null) {
            try {
                content.close();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            content = null;
        }
    }
}
