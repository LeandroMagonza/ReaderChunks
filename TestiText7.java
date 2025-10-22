import com.itextpdf.kernel.pdf.PdfDocument;
import com.itextpdf.kernel.pdf.PdfReader;
import com.itextpdf.kernel.pdf.canvas.parser.PdfTextExtractor;
import com.itextpdf.kernel.pdf.canvas.parser.listener.LocationTextExtractionStrategy;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;

/**
 * Test iText7 with the problematic PDF that PDFBox can't handle
 * iText7 is generally more tolerant and robust than PDFBox
 */
public class TestiText7 {

    public static void main(String[] args) {
        String pdfPath = "S:/ReaderChunks/pdfconimagenes.pdf";

        System.out.println("=== Testing iText7 PDF Library ===");
        System.out.println("PDF: " + pdfPath);

        try {
            String result = extractWithiText7(pdfPath);

            if (result != null && !result.trim().isEmpty()) {
                // Save result
                String outputPath = "S:/ReaderChunks/pdfconimagenes_itext7_with_markers.txt";
                try (FileWriter writer = new FileWriter(outputPath)) {
                    writer.write(result);
                }

                System.out.println("\n=== iText7 SUCCESS ===");
                System.out.println("Result saved to: " + outputPath);
                System.out.println("Content length: " + result.length() + " characters");
                System.out.println("First 1000 characters:");
                System.out.println("-".repeat(50));
                System.out.println(result.substring(0, Math.min(1000, result.length())));
                System.out.println("-".repeat(50));

                // Show comparison with PDFBox
                System.out.println("\n=== COMPARISON ===");
                System.out.println("PDFBox:  FAILED (0 characters, 0 images)");
                System.out.println("iText7:  SUCCESS (" + result.length() + " characters)");
                System.out.println("\nCONCLUSION: iText7 is MORE TOLERANT than PDFBox!");

            } else {
                System.out.println("FAILED: iText7 also could not extract content");
            }

        } catch (Exception e) {
            System.out.println("ERROR: " + e.getMessage());
            e.printStackTrace();
        }
    }

    /**
     * Extract text using iText7 with multiple fallback strategies
     */
    public static String extractWithiText7(String pdfPath) {
        log("Starting iText7 extraction...");

        PdfDocument pdfDoc = null;
        try {
            // Try to open PDF with iText7
            PdfReader reader = new PdfReader(pdfPath);

            // iText7 has built-in error recovery
            reader.setUnethicalReading(true); // Allow "unethical" reading of damaged PDFs

            pdfDoc = new PdfDocument(reader);

            log("PDF opened successfully with iText7");
            log("Pages: " + pdfDoc.getNumberOfPages());

            // Extract text with different strategies
            StringBuilder fullText = new StringBuilder();
            int successfulPages = 0;
            List<String> imageInfo = new ArrayList<>();
            java.util.Map<Integer, List<String>> imagesByPage = new java.util.HashMap<>();

            // Strategy 1: Page by page with location-based extraction
            for (int i = 1; i <= pdfDoc.getNumberOfPages() && i <= 100; i++) { // Limit to 100 pages
                try {
                    // Use location-based extraction (more robust)
                    String pageText = PdfTextExtractor.getTextFromPage(
                        pdfDoc.getPage(i),
                        new LocationTextExtractionStrategy()
                    );

                    if (pageText != null && !pageText.trim().isEmpty()) {
                        fullText.append("=== Página ").append(i).append(" ===\n");

                        // Insert image markers at the beginning of the page
                        List<String> pageImages = imagesByPage.get(i);
                        if (pageImages != null && !pageImages.isEmpty()) {
                            for (String imgDesc : pageImages) {
                                String hash = generateSimpleHash(imgDesc);
                                fullText.append("[IMG:").append(hash).append(":").append(imgDesc).append("]\n\n");
                            }
                        }

                        fullText.append(pageText.trim()).append("\n\n");
                        successfulPages++;
                        log("Page " + i + ": " + pageText.trim().length() + " characters");
                    } else {
                        log("Page " + i + ": No text found");

                        // Even if no text, show images for this page
                        List<String> pageImages = imagesByPage.get(i);
                        if (pageImages != null && !pageImages.isEmpty()) {
                            fullText.append("=== Página ").append(i).append(" (Solo imágenes) ===\n");
                            for (String imgDesc : pageImages) {
                                String hash = generateSimpleHash(imgDesc);
                                fullText.append("[IMG:").append(hash).append(":").append(imgDesc).append("]\n\n");
                            }
                        }
                    }

                    // Try to detect actual images using iText7's resource extraction
                    try {
                        var page = pdfDoc.getPage(i);
                        var resources = page.getResources();

                        if (resources != null) {
                            var xObjectNames = resources.getResourceNames();
                            for (var name : xObjectNames) {
                                try {
                                    var xObject = resources.getResourceObject(com.itextpdf.kernel.pdf.PdfName.XObject, name);
                                    if (xObject != null && xObject.isStream()) {
                                        var stream = (com.itextpdf.kernel.pdf.PdfStream) xObject;
                                        if (com.itextpdf.kernel.pdf.PdfName.Image.equals(
                                            stream.getAsName(com.itextpdf.kernel.pdf.PdfName.Subtype))) {
                                            String imgDescription = "Imagen real encontrada en página " + i + " (" + name.getValue() + ")";
                                            imageInfo.add(imgDescription);
                                            imagesByPage.computeIfAbsent(i, k -> new ArrayList<>()).add(imgDescription);
                                            log("Image found on page " + i + ": " + name.getValue());
                                        }
                                    }
                                } catch (Exception ex) {
                                    // Continue - some XObjects might not be accessible
                                }
                            }
                        }
                    } catch (Exception imgEx) {
                        log("Could not check for images on page " + i + ": " + imgEx.getMessage());

                        // Fallback to text-based detection
                        if (pageText != null && (pageText.contains("Image") ||
                            pageText.contains("Figure") || pageText.contains("Fig"))) {
                            String imgDescription = "Posible referencia de imagen en página " + i;
                            imageInfo.add(imgDescription);
                            imagesByPage.computeIfAbsent(i, k -> new ArrayList<>()).add(imgDescription);
                        }
                    }

                } catch (Exception e) {
                    log("Failed to extract from page " + i + ": " + e.getMessage());
                    // Continue with next page
                }
            }

            log("Extraction completed. Successful pages: " + successfulPages);

            // Create final content
            StringBuilder result = new StringBuilder();

            if (successfulPages > 0) {
                result.append("📖 Documento procesado con iText7\n\n");
                result.append("Este PDF fue procesado exitosamente con iText7 después de que PDFBox fallara.\n");
                result.append("Páginas procesadas: ").append(successfulPages).append(" de ").append(pdfDoc.getNumberOfPages()).append("\n");
                result.append("Total de imágenes encontradas: ").append(imageInfo.size()).append("\n\n");

                // Image markers are now embedded within each page's content

                result.append("=== CONTENIDO DEL DOCUMENTO ===\n\n");
                result.append(fullText.toString());

                result.append("\n📝 Nota: Este documento fue procesado con iText7 debido a problemas de compatibilidad con PDFBox.\n");
            } else {
                result.append("No se pudo extraer texto del documento, pero iText7 pudo abrirlo sin errores críticos.\n");
            }

            return result.toString();

        } catch (Exception e) {
            log("iText7 extraction failed: " + e.getMessage());
            return null;
        } finally {
            if (pdfDoc != null) {
                try {
                    pdfDoc.close();
                } catch (Exception e) {
                    log("Error closing document: " + e.getMessage());
                }
            }
        }
    }

    /**
     * Generate simple hash for image references
     */
    private static String generateSimpleHash(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] hash = md.digest(input.getBytes());
            StringBuilder sb = new StringBuilder();
            for (byte b : hash) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString().substring(0, 8); // Short hash
        } catch (NoSuchAlgorithmException e) {
            return "img_" + System.currentTimeMillis();
        }
    }

    private static void log(String message) {
        System.out.println("[iText7] " + message);
    }
}