import com.itextpdf.kernel.pdf.PdfDocument;
import com.itextpdf.kernel.pdf.PdfReader;
import com.itextpdf.kernel.pdf.canvas.parser.PdfTextExtractor;
import com.itextpdf.kernel.pdf.canvas.parser.listener.LocationTextExtractionStrategy;
import com.itextpdf.kernel.pdf.PdfPage;
import com.itextpdf.kernel.pdf.PdfResources;
import com.itextpdf.kernel.pdf.PdfName;
import com.itextpdf.kernel.pdf.PdfStream;
import com.itextpdf.kernel.pdf.xobject.PdfImageXObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.FileWriter;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.HashMap;
import java.util.Map;

/**
 * Generate PDF content in CORRECT format for the app:
 * - One paragraph per line
 * - Images as [IMG:hash:description] integrated in the text flow
 * - No BREAK separators
 */
public class TestCorrectFormat {

    static class ImageInfo {
        String hash;
        String fileName;
        int pageNumber;

        ImageInfo(String hash, String fileName, int pageNumber) {
            this.hash = hash;
            this.fileName = fileName;
            this.pageNumber = pageNumber;
        }
    }

    public static void main(String[] args) {
        String pdfPath = "pdfconimagenes.pdf";
        String outputFile = "correct_format_result.txt";
        String outputDir = "correct_format_images";

        System.out.println("=== GENERANDO FORMATO CORRECTO PARA LA APP ===");
        System.out.println("PDF: " + pdfPath);

        try {
            String result = extractInCorrectFormat(pdfPath, outputDir);

            // Write to file
            try (FileWriter writer = new FileWriter(outputFile)) {
                writer.write(result);
            }

            System.out.println("\n=== RESULTADO ===");
            System.out.println("Archivo generado: " + outputFile);
            System.out.println("Formato: Un párrafo por línea + imágenes integradas");
            System.out.println("Líneas generadas: " + result.split("\n").length);
            System.out.println("Primeras 10 líneas:");
            System.out.println("-".repeat(50));
            String[] lines = result.split("\n");
            for (int i = 0; i < Math.min(10, lines.length); i++) {
                System.out.println((i+1) + ": " + lines[i]);
            }
            System.out.println("-".repeat(50));

        } catch (Exception e) {
            System.err.println("Error: " + e.getMessage());
            e.printStackTrace();
        }
    }

    /**
     * Extract in the correct format that the app expects
     */
    public static String extractInCorrectFormat(String pdfPath, String outputDir) throws Exception {
        PdfDocument pdfDoc = null;

        try {
            // Create output directory for images
            File imgDir = new File(outputDir);
            if (!imgDir.exists()) {
                imgDir.mkdirs();
            }

            // Open PDF with iText7
            PdfReader reader = new PdfReader(pdfPath);
            reader.setUnethicalReading(true);
            pdfDoc = new PdfDocument(reader);

            System.out.println("PDF abierto: " + pdfDoc.getNumberOfPages() + " páginas");

            // Extract images first
            List<ImageInfo> images = extractImages(pdfDoc, imgDir);
            System.out.println("Imágenes extraídas: " + images.size());

            // Extract text in correct format
            return extractTextCorrectFormat(pdfDoc, images);

        } finally {
            if (pdfDoc != null) {
                try {
                    pdfDoc.close();
                } catch (Exception e) {
                    System.err.println("Error cerrando documento: " + e.getMessage());
                }
            }
        }
    }

    /**
     * Extract text in the CORRECT app format: paragraph per line with images integrated
     */
    private static String extractTextCorrectFormat(PdfDocument document, List<ImageInfo> images) {
        // Group images by page
        Map<Integer, List<ImageInfo>> imagesByPage = new HashMap<>();
        for (ImageInfo img : images) {
            imagesByPage.computeIfAbsent(img.pageNumber, k -> new ArrayList<>()).add(img);
        }

        List<String> paragraphs = new ArrayList<>();
        int totalPages = document.getNumberOfPages();
        int maxPagesToProcess = Math.min(50, totalPages); // Limit for test

        for (int i = 1; i <= maxPagesToProcess; i++) {
            try {
                // Get images for this page FIRST
                List<ImageInfo> pageImages = imagesByPage.get(i);
                if (pageImages != null && !pageImages.isEmpty()) {
                    for (ImageInfo img : pageImages) {
                        paragraphs.add("[IMG:" + img.hash + ":Imagen de la página " + i + "]");
                    }
                }

                // Extract text from page
                String pageText = "";
                try {
                    pageText = PdfTextExtractor.getTextFromPage(
                        document.getPage(i),
                        new LocationTextExtractionStrategy()
                    );
                } catch (Exception e) {
                    System.err.println("Error extrayendo texto página " + i + ": " + e.getMessage());
                }

                // Process text into paragraphs
                if (pageText != null && !pageText.trim().isEmpty()) {
                    // Split into paragraphs based on double line breaks
                    String[] textParagraphs = pageText.split("\\n\\s*\\n");

                    for (String para : textParagraphs) {
                        // Clean paragraph: normalize whitespace
                        String cleanPara = para.trim().replaceAll("\\s+", " ");

                        // Only add substantial paragraphs
                        if (!cleanPara.isEmpty() && cleanPara.length() > 3) {
                            paragraphs.add(cleanPara);
                        }
                    }

                    System.out.println("Página " + i + ": " + textParagraphs.length + " párrafos extraídos");
                }

            } catch (Exception e) {
                System.err.println("Error procesando página " + i + ": " + e.getMessage());
            }
        }

        // Generate final format: paragraphs separated by double line breaks (for SentenceSegmenter)
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < paragraphs.size(); i++) {
            result.append(paragraphs.get(i));
            if (i < paragraphs.size() - 1) {
                result.append("\n\n"); // Double line break required by Android SentenceSegmenter
            }
        }

        System.out.println("Total de párrafos generados: " + paragraphs.size());
        return result.toString();
    }

    /**
     * Extract images (simplified version)
     */
    private static List<ImageInfo> extractImages(PdfDocument document, File outputDir) {
        List<ImageInfo> images = new ArrayList<>();

        try {
            int totalPages = document.getNumberOfPages();
            int maxPagesToProcess = Math.min(50, totalPages);

            for (int pageNum = 1; pageNum <= maxPagesToProcess; pageNum++) {
                try {
                    PdfPage page = document.getPage(pageNum);
                    if (page == null) continue;

                    PdfResources resources = page.getResources();
                    if (resources != null) {
                        for (PdfName name : resources.getResourceNames()) {
                            try {
                                com.itextpdf.kernel.pdf.PdfObject obj = resources.getResourceObject(PdfName.XObject, name);

                                if (obj != null && obj.isStream()) {
                                    PdfStream stream = (PdfStream) obj;

                                    if (PdfName.Image.equals(stream.getAsName(PdfName.Subtype))) {
                                        try {
                                            PdfImageXObject imageXObject = new PdfImageXObject(stream);
                                            String imageHash = generateImageHash(name.getValue() + "_page" + pageNum);
                                            String fileName = imageHash + ".jpg";

                                            File imageFile = new File(outputDir, fileName);

                                            if (!imageFile.exists()) {
                                                saveImage(imageXObject, imageFile);
                                            }

                                            if (imageFile.exists() && imageFile.length() > 0) {
                                                images.add(new ImageInfo(imageHash, fileName, pageNum));
                                                System.out.println("Imagen guardada: " + fileName + " (página " + pageNum + ")");
                                            }

                                        } catch (Exception e) {
                                            System.err.println("Error procesando imagen página " + pageNum + ": " + e.getMessage());
                                        }
                                    }
                                }
                            } catch (Exception e) {
                                // Continue with next resource
                            }
                        }
                    }
                } catch (Exception e) {
                    System.err.println("Error procesando página " + pageNum + ": " + e.getMessage());
                }
            }
        } catch (Exception e) {
            System.err.println("Error extrayendo imágenes: " + e.getMessage());
        }

        return images;
    }

    private static void saveImage(PdfImageXObject image, File outputFile) {
        try (FileOutputStream fos = new FileOutputStream(outputFile)) {
            byte[] imageBytes = image.getImageBytes();
            if (imageBytes != null && imageBytes.length > 0) {
                fos.write(imageBytes);
            }
        } catch (Exception e) {
            System.err.println("Error guardando imagen " + outputFile.getName() + ": " + e.getMessage());
            if (outputFile.exists()) {
                outputFile.delete();
            }
        }
    }

    private static String generateImageHash(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] hash = md.digest(input.getBytes());
            StringBuilder sb = new StringBuilder();
            for (byte b : hash) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            return "img_" + System.currentTimeMillis();
        }
    }
}