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
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.HashMap;
import java.util.Map;

/**
 * Test exact same flow as Android app - simulate hybrid system
 */
public class TestAndroidFlow {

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
        String outputFile = "android_flow_result.txt";
        String outputDir = "android_flow_images";

        System.out.println("=== SIMULANDO FLUJO EXACTO DE ANDROID ===");
        System.out.println("PDF: " + pdfPath);

        // Primero simular que PDFBox falla, entonces usa iText7 como fallback
        System.out.println("[PDFBox] Simulando fallo de PDFBox...");
        System.out.println("[Hybrid] 🔄 Switching to iText7 fallback");

        try {
            String result = extractWithiText7AndroidStyle(pdfPath, outputDir);

            // Write to file
            try (FileWriter writer = new FileWriter(outputFile)) {
                writer.write(result);
            }

            System.out.println("\n=== RESULTADO ===");
            System.out.println("Archivo generado: " + outputFile);
            System.out.println("Longitud: " + result.length() + " caracteres");
            System.out.println("Primeros 500 caracteres:");
            System.out.println("-".repeat(50));
            System.out.println(result.substring(0, Math.min(500, result.length())));
            System.out.println("-".repeat(50));

            System.out.println("\n[Hybrid] ✅ iText7 processed PDF successfully");

        } catch (Exception e) {
            System.err.println("[Hybrid] ❌ Both PDFBox and iText7 failed: " + e.getMessage());
            e.printStackTrace();
        }
    }

    /**
     * Extract using exact same logic as Android IText7TextExtractorImpl
     */
    public static String extractWithiText7AndroidStyle(String pdfPath, String outputDir) throws Exception {
        PdfDocument pdfDoc = null;

        try {
            // Create output directory for images (same as Android)
            File imgDir = new File(outputDir);
            if (!imgDir.exists()) {
                imgDir.mkdirs();
            }

            // Try to open PDF with iText7 (same settings as Android)
            PdfReader reader = new PdfReader(pdfPath);
            reader.setUnethicalReading(true); // Allow "unethical" reading of damaged PDFs

            pdfDoc = new PdfDocument(reader);

            System.out.println("[iText7] PDF opened successfully");
            System.out.println("[iText7] Pages: " + pdfDoc.getNumberOfPages());

            // Extract images first using Android directory structure
            List<ImageInfo> images = extractImagesAndroidStyle(pdfDoc, imgDir);
            System.out.println("[iText7] Extracted " + images.size() + " images");

            // Extract text with image markers (same logic as Android)
            String result = extractTextWithImageMarkersAndroidStyle(pdfDoc, images);

            System.out.println("[iText7] Text extraction completed successfully");
            return result;

        } finally {
            if (pdfDoc != null) {
                try {
                    pdfDoc.close();
                } catch (Exception e) {
                    System.err.println("[iText7] Error closing document: " + e.getMessage());
                }
            }
        }
    }

    /**
     * Extract images using exact same logic as Android
     */
    private static List<ImageInfo> extractImagesAndroidStyle(PdfDocument document, File outputDir) {
        List<ImageInfo> images = new ArrayList<>();

        try {
            System.out.println("[iText7] Starting image extraction");
            System.out.println("[iText7] Images directory: " + outputDir.getAbsolutePath());

            int totalPages = document.getNumberOfPages();
            int maxPagesToProcess = Math.min(50, totalPages); // Same limit as Android

            int pagesWithResources = 0;
            int xObjectsFound = 0;
            int imagesFound = 0;
            int imagesSaved = 0;

            for (int pageNum = 1; pageNum <= maxPagesToProcess; pageNum++) {
                try {
                    PdfPage page = document.getPage(pageNum);
                    if (page == null) {
                        System.err.println("[iText7] Skipping null page " + pageNum);
                        continue;
                    }

                    PdfResources resources = page.getResources();
                    if (resources != null) {
                        pagesWithResources++;
                        int xObjectCountOnPage = 0;

                        for (PdfName name : resources.getResourceNames()) {
                            xObjectCountOnPage++;
                            xObjectsFound++;

                            try {
                                com.itextpdf.kernel.pdf.PdfObject obj = resources.getResourceObject(PdfName.XObject, name);

                                if (obj != null && obj.isStream()) {
                                    PdfStream stream = (PdfStream) obj;

                                    if (PdfName.Image.equals(stream.getAsName(PdfName.Subtype))) {
                                        imagesFound++;

                                        try {
                                            // Create image object
                                            PdfImageXObject imageXObject = new PdfImageXObject(stream);

                                            // Debug: log detected image
                                            if (pageNum <= 20) {
                                                System.out.println("[iText7] Page " + pageNum + ": Found PDImageXObject #" + imagesFound +
                                                                 " - " + imageXObject.getWidth() + "x" + imageXObject.getHeight());
                                            }

                                            // Generate unique hash for image - same as Android
                                            String imageHash = generateImageHashAndroidStyle(name.getValue() + "_page" + pageNum);
                                            String fileName = imageHash + ".jpg";

                                            File imageFile = new File(outputDir, fileName);

                                            // Save image if not already exists
                                            if (!imageFile.exists()) {
                                                System.out.println("[iText7]   Attempting to save: " + fileName);
                                                saveImageAndroidStyle(imageXObject, imageFile);
                                            }

                                            // Only add if image was successfully processed
                                            if (imageFile.exists() && imageFile.length() > 0) {
                                                images.add(new ImageInfo(imageHash, fileName, pageNum));
                                                imagesSaved++;
                                                System.out.println("[iText7]   ✓ Successfully saved: " + fileName +
                                                      " (" + imageFile.length() + " bytes)");
                                            } else {
                                                System.err.println("[iText7]   ✗ Failed to save: " + fileName);
                                            }

                                        } catch (Exception e) {
                                            System.err.println("[iText7] Page " + pageNum + ": ERROR processing image: " + e.getMessage());
                                        }
                                    } else {
                                        // XObject is not an image (could be form, group, etc.)
                                        if (pageNum <= 20) {
                                            PdfName subtype = stream.getAsName(PdfName.Subtype);
                                            System.out.println("[iText7] Page " + pageNum + ": XObject is NOT an image, subtype: " +
                                                             (subtype != null ? subtype.getValue() : "null"));
                                        }
                                    }
                                }
                            } catch (Exception e) {
                                if (pageNum <= 20) {
                                    System.err.println("[iText7] Page " + pageNum + ": ERROR getting XObject: " + e.getMessage());
                                }
                            }
                        }

                        if (xObjectCountOnPage > 0 && pageNum <= 20) {
                            System.out.println("[iText7] Page " + pageNum + " has " + xObjectCountOnPage + " XObjects total");
                        }
                    }
                } catch (Exception e) {
                    System.err.println("[iText7] ERROR accessing page " + pageNum + ": " + e.getMessage());
                }
            }

            System.out.println("\n[iText7] === EXTRACTION SUMMARY ===");
            System.out.println("[iText7] Pages with resources: " + pagesWithResources);
            System.out.println("[iText7] Total XObjects found: " + xObjectsFound);
            System.out.println("[iText7] Images detected: " + imagesFound);
            System.out.println("[iText7] Images successfully saved: " + imagesSaved);

        } catch (Exception e) {
            System.err.println("[iText7] Error extracting images: " + e.getMessage());
        }

        System.out.println("[iText7] Image extraction completed. Total images: " + images.size());
        return images;
    }

    /**
     * Extract text with image markers using exact Android logic
     * IMPORTANT: Must use DOUBLE LINE BREAKS between paragraphs (required by SentenceSegmenter)
     */
    private static String extractTextWithImageMarkersAndroidStyle(PdfDocument document, List<ImageInfo> images) {
        // Group images by page (same as Android)
        Map<Integer, List<ImageInfo>> imagesByPage = new HashMap<>();
        for (ImageInfo img : images) {
            imagesByPage.computeIfAbsent(img.pageNumber, k -> new ArrayList<>()).add(img);
        }

        List<String> paragraphs = new ArrayList<>();
        int successfulPages = 0;
        int totalPages = document.getNumberOfPages();
        int maxPagesToProcess = Math.min(100, totalPages);

        System.out.println("[iText7] Processing " + maxPagesToProcess + " pages...");

        for (int i = 1; i <= maxPagesToProcess; i++) {
            try {
                // Extract text from page
                String pageText = "";
                try {
                    pageText = PdfTextExtractor.getTextFromPage(
                        document.getPage(i),
                        new LocationTextExtractionStrategy()
                    );
                } catch (Exception e) {
                    System.err.println("[iText7] Failed to extract text from page " + i + ": " + e.getMessage());
                }

                // Get images for this page
                List<ImageInfo> pageImages = imagesByPage.get(i);

                boolean hasText = pageText != null && !pageText.trim().isEmpty();
                boolean hasImages = pageImages != null && !pageImages.isEmpty();

                if (hasImages) {
                    // Insert image markers as separate paragraphs (same as Android)
                    for (ImageInfo img : pageImages) {
                        String imageMarker = "[IMG:" + img.hash + ":Imagen de la página " + i + "]";
                        paragraphs.add(imageMarker);
                        System.out.println("[iText7] Added image marker: " + imageMarker);
                    }
                }

                if (hasText) {
                    // Split text into paragraphs by double line breaks (preserve existing paragraph structure)
                    String[] textParagraphs = pageText.split("\\n\\s*\\n");
                    for (String para : textParagraphs) {
                        String cleaned = para.trim();
                        if (!cleaned.isEmpty()) {
                            paragraphs.add(cleaned);
                        }
                    }
                    successfulPages++;
                    System.out.println("[iText7] Page " + i + ": " + pageText.trim().length() + " characters, " + textParagraphs.length + " paragraphs");
                }

            } catch (Exception e) {
                System.err.println("[iText7] Failed to process page " + i + ": " + e.getMessage());
            }
        }

        System.out.println("[iText7] Extraction completed: " + successfulPages + " pages with text, " + paragraphs.size() + " total paragraphs");

        // Convert to proper app format: paragraphs separated by double line breaks (required by SentenceSegmenter)
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < paragraphs.size(); i++) {
            result.append(paragraphs.get(i));
            if (i < paragraphs.size() - 1) {
                result.append("\n\n"); // Double line break required by SentenceSegmenter
            }
        }

        return result.toString();
    }

    /**
     * Save image - same logic as Android
     */
    private static void saveImageAndroidStyle(PdfImageXObject image, File outputFile) {
        FileOutputStream fos = null;
        try {
            // Get image bytes from iText7
            byte[] imageBytes = image.getImageBytes();

            if (imageBytes == null || imageBytes.length == 0) {
                System.err.println("[iText7] Empty image data for: " + outputFile.getName());
                return;
            }

            // Save raw image data
            fos = new FileOutputStream(outputFile);
            fos.write(imageBytes);

            System.out.println("[iText7] Successfully saved image: " + outputFile.getName() +
                  " (" + imageBytes.length + " bytes)");

        } catch (Exception e) {
            System.err.println("[iText7] Error saving image " + outputFile.getName() + ": " + e.getMessage());
            // Clean up failed file
            if (outputFile.exists()) {
                outputFile.delete();
            }
        } finally {
            if (fos != null) {
                try {
                    fos.close();
                } catch (Exception e) {
                    System.err.println("[iText7] Error closing file stream: " + e.getMessage());
                }
            }
        }
    }

    /**
     * Generate image hash - same method as Android
     */
    private static String generateImageHashAndroidStyle(String imageInfo) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] hash = md.digest(imageInfo.getBytes());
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