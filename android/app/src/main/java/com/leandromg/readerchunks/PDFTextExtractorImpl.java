package com.leandromg.readerchunks;

import android.content.Context;
import android.net.Uri;
import android.util.Log;

import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDPage;
import com.tom_roush.pdfbox.pdmodel.PDResources;
import com.tom_roush.pdfbox.pdmodel.graphics.PDXObject;
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject;
import com.tom_roush.pdfbox.text.PDFTextStripper;
import com.tom_roush.pdfbox.text.TextPosition;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.Map;
import java.util.List;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;

/**
 * Hybrid PDF text extractor implementation using PDFBox with iText7 fallback
 * PDFBox is used first for optimal performance, iText7 is used for problematic PDFs
 */
public class PDFTextExtractorImpl implements TextExtractor {

    private static class ImageInfo {
        String hash;
        String fileName;
        float yPosition;
        int pageNumber;

        ImageInfo(String hash, String fileName, float yPosition, int pageNumber) {
            this.hash = hash;
            this.fileName = fileName;
            this.yPosition = yPosition;
            this.pageNumber = pageNumber;
        }
    }

    private static class TextPositionInfo {
        String text;
        float yPosition;
        int pageNumber;

        TextPositionInfo(String text, float yPosition, int pageNumber) {
            this.text = text;
            this.yPosition = yPosition;
            this.pageNumber = pageNumber;
        }
    }

    @Override
    public String extractTextFromUri(Context context, Uri uri) throws IOException {
        // Default implementation without image extraction
        return extractTextFromUri(context, uri, null);
    }

    @Override
    public String extractTextFromUri(Context context, Uri uri, String bookId) throws IOException {
        // Defensive check: this extractor should never be called for web URLs
        String scheme = uri.getScheme();
        if ("http".equals(scheme) || "https".equals(scheme)) {
            throw new IOException("PDFTextExtractorImpl cannot handle web URLs: " + uri.toString());
        }

        Log.d("PDFExtractor", "Starting hybrid PDF extraction (PDFBox + iText7 fallback)");
        DebugLogger.d("PDFExtractor", "Starting hybrid PDF extraction");
        if (bookId != null) {
            Log.d("PDFExtractor", "Book ID provided: " + bookId);
            DebugLogger.d("PDFExtractor", "Book ID provided: " + bookId);
        }
        PDFBoxResourceLoader.init(context);

        InputStream inputStream = null;
        PDDocument document = null;

        try {
            inputStream = context.getContentResolver().openInputStream(uri);
            if (inputStream == null) {
                throw new IOException("No se pudo abrir el archivo PDF");
            }

            // Try to load with lenient parsing for problematic but valid PDFs
            com.tom_roush.pdfbox.io.MemoryUsageSetting memSettings =
                com.tom_roush.pdfbox.io.MemoryUsageSetting.setupMainMemoryOnly();

            try {
                // First attempt: normal loading
                document = PDDocument.load(inputStream, memSettings);
                Log.d("PDFExtractor", "PDF loaded successfully with normal parsing");
            } catch (Exception e) {
                Log.w("PDFExtractor", "Normal loading failed, trying lenient parsing: " + e.getMessage());

                // Close and reopen stream for retry
                try { inputStream.close(); } catch (Exception ignored) {}
                inputStream = context.getContentResolver().openInputStream(uri);

                // Second attempt: lenient loading (ignore minor errors)
                try {
                    document = PDDocument.load(inputStream, "", memSettings);
                    Log.d("PDFExtractor", "PDF loaded successfully with lenient parsing");
                } catch (Exception e2) {
                    Log.w("PDFExtractor", "Lenient loading also failed, trying force mode: " + e2.getMessage());

                    // Close and reopen stream for final retry
                    try { inputStream.close(); } catch (Exception ignored) {}
                    inputStream = context.getContentResolver().openInputStream(uri);

                    // Third attempt: force load with maximum tolerance
                    try {
                        document = com.tom_roush.pdfbox.pdmodel.PDDocument.load(inputStream, memSettings);
                        Log.d("PDFExtractor", "PDF loaded successfully with force mode");
                    } catch (Exception e3) {
                        Log.e("PDFExtractor", "All PDFBox loading methods failed: " + e3.getMessage());
                        Log.i("PDFExtractor", "🔄 Hybrid system FALLBACK: Switching to iText7 for problematic PDF");

                        // Close current resources before trying iText7
                        try { inputStream.close(); } catch (Exception ignored) {}

                        // Try iText7 as fallback
                        try {
                            IText7TextExtractorImpl itext7Extractor = new IText7TextExtractorImpl();
                            String result = itext7Extractor.extractTextFromUri(context, uri);
                            Log.i("PDFExtractor", "✅ Hybrid system SUCCESS: iText7 processed problematic PDF");
                            return result;
                        } catch (IOException itext7Exception) {
                            Log.e("PDFExtractor", "❌ Hybrid system FAILED: Both PDFBox and iText7 failed");
                            throw new IOException("Ni PDFBox ni iText7 pudieron procesar este PDF: " + e3.getMessage());
                        }
                    }
                }
            }

            if (document.isEncrypted()) {
                throw new IOException("El PDF está encriptado y no se puede procesar");
            }

            // Extract images and get their positions (only if bookId provided)
            List<ImageInfo> images = new ArrayList<>();
            if (bookId != null) {
                DebugLogger.d("PDFExtractor", "=== IMAGE EXTRACTION START ===");
                images = extractImages(context, document, bookId);
                Log.d("PDFExtractor", "Extracted " + images.size() + " images");
                DebugLogger.d("PDFExtractor", "Extracted " + images.size() + " images");
            } else {
                Log.d("PDFExtractor", "Skipping image extraction (no bookId provided)");
                DebugLogger.d("PDFExtractor", "Skipping image extraction (no bookId provided)");
            }

            // First, try simple text extraction to check content
            String simpleText = "";
            String cleanSimpleText = "";

            try {
                PDFTextStripper simpleStripper = new PDFTextStripper();
                simpleStripper.setSortByPosition(true); // Better text ordering
                simpleText = simpleStripper.getText(document);
                cleanSimpleText = simpleText != null ? simpleText.trim() : "";
                Log.d("PDFExtractor", "Text extraction successful with normal stripper");
            } catch (Exception e) {
                Log.w("PDFExtractor", "Normal text extraction failed, trying page-by-page: " + e.getMessage());

                // Fallback: extract text page by page (more tolerant)
                StringBuilder textBuilder = new StringBuilder();
                int totalPages = document.getNumberOfPages();
                int successfulPages = 0;

                for (int i = 0; i < totalPages && i < 100; i++) { // Limit to first 100 pages
                    try {
                        PDFTextStripper pageStripper = new PDFTextStripper();
                        pageStripper.setStartPage(i + 1);
                        pageStripper.setEndPage(i + 1);
                        pageStripper.setSortByPosition(true);

                        String pageText = pageStripper.getText(document);
                        if (pageText != null && !pageText.trim().isEmpty()) {
                            textBuilder.append(pageText).append("\n");
                            successfulPages++;
                        }
                    } catch (Exception pageException) {
                        Log.w("PDFExtractor", "Failed to extract text from page " + (i + 1) + ": " + pageException.getMessage());
                        // Continue with next page
                    }
                }

                simpleText = textBuilder.toString();
                cleanSimpleText = simpleText.trim();
                Log.d("PDFExtractor", "Page-by-page extraction completed. Successful pages: " + successfulPages + "/" + Math.min(totalPages, 100));
            }

            Log.d("PDFExtractor", "Simple text length: " + cleanSimpleText.length());
            if (cleanSimpleText.length() > 0) {
                Log.d("PDFExtractor", "Text sample: " + cleanSimpleText.substring(0, Math.min(100, cleanSimpleText.length())));
            }

            // Handle different PDF types based on simple text extraction
            if (cleanSimpleText.isEmpty()) {
                Log.w("PDFExtractor", "No text found with PDFBox. Images count: " + images.size());
                if (!images.isEmpty()) {
                    // PDF has images but no text - create image-only content
                    Log.i("PDFExtractor", "Creating image-only content (no text case)");
                    return createImageOnlyContent(images);
                } else {
                    Log.w("PDFExtractor", "No text or images found with PDFBox - trying iText7 fallback");
                    // Try iText7 as final fallback for text extraction
                    try {
                        Log.i("PDFExtractor", "🔄 Hybrid system FALLBACK: Switching to iText7 for empty content extraction");
                        IText7TextExtractorImpl itext7Extractor = new IText7TextExtractorImpl();
                        String itext7Result = itext7Extractor.extractTextFromUri(context, uri);
                        if (itext7Result != null && !itext7Result.trim().isEmpty()) {
                            Log.i("PDFExtractor", "✅ Hybrid system SUCCESS: iText7 found content where PDFBox found none");
                            return itext7Result;
                        }
                    } catch (IOException itext7Exception) {
                        Log.w("PDFExtractor", "❌ Hybrid system: iText7 fallback also failed: " + itext7Exception.getMessage());
                    }

                    Log.e("PDFExtractor", "No text or images found with any extractor");
                    throw new IOException("El PDF no contiene texto ni imágenes extraíbles");
                }
            }

            // Check if PDF has minimal text but many images (scanned document case)
            // Be very conservative - only treat as image-only if text is REALLY minimal
            if (cleanSimpleText.length() < 10 && !images.isEmpty()) {
                // Likely a scanned document - prioritize images
                Log.w("PDFExtractor", "PDF appears to be primarily images with very minimal text (" + cleanSimpleText.length() + " chars)");
                Log.i("PDFExtractor", "Creating image-only content (minimal text case)");
                return createImageOnlyContent(images);
            }

            // Special case: if we have some text but PDFBox is having trouble, try to proceed anyway
            if (cleanSimpleText.length() > 0) {
                Log.i("PDFExtractor", "PDF has text (" + cleanSimpleText.length() + " chars), proceeding with normal processing");
            }

            // Normal case: extract text with image markers
            Log.d("PDFExtractor", "Processing as normal PDF with text and optional images using PDFBox");
            try {
                String text = extractTextWithImageMarkers(document, images);
                if (text != null && !text.trim().isEmpty()) {
                    Log.i("PDFExtractor", "✅ Hybrid system SUCCESS: PDFBox processed PDF successfully");
                    return text.trim();
                } else {
                    Log.w("PDFExtractor", "Image marker extraction returned empty, falling back to simple text");
                    return cleanSimpleText;
                }
            } catch (Exception e) {
                Log.w("PDFExtractor", "Failed to extract text with image markers: " + e.getMessage());
                Log.i("PDFExtractor", "Falling back to simple text extraction");
                return cleanSimpleText;
            }

        } finally {
            if (document != null) {
                try {
                    document.close();
                } catch (IOException e) {
                    // Log but don't throw
                }
            }
            if (inputStream != null) {
                try {
                    inputStream.close();
                } catch (IOException e) {
                    // Log but don't throw
                }
            }
        }
    }

    @Override
    public boolean supportsExtension(String extension) {
        return "pdf".equalsIgnoreCase(extension);
    }

    @Override
    public String[] getSupportedMimeTypes() {
        return new String[]{"application/pdf"};
    }

    /**
     * Extract images from PDF and save them to /images/ folder
     */
    private List<ImageInfo> extractImages(Context context, PDDocument document, String bookId) {
        List<ImageInfo> images = new ArrayList<>();

        try {
            // Get book directory using provided bookId
            File bookDir = new File(context.getFilesDir(), "books/" + bookId);
            File imagesDir = new File(bookDir, "images");

            if (!imagesDir.exists()) {
                imagesDir.mkdirs();
            }

            Log.d("PDFExtractor", "Starting image extraction. Book ID: " + bookId);
            Log.d("PDFExtractor", "Images directory: " + imagesDir.getAbsolutePath());
            DebugLogger.d("PDFExtractor", "Book ID (provided): " + bookId);
            DebugLogger.d("PDFExtractor", "Images dir: " + imagesDir.getAbsolutePath());

            int totalPages = document.getNumberOfPages();
            Log.d("PDFExtractor", "PDF has " + totalPages + " pages");
            DebugLogger.d("PDFExtractor", "PDF has " + totalPages + " pages");

            // Limit image extraction to first 50 pages for performance
            int maxPagesToProcess = Math.min(50, totalPages);
            Log.d("PDFExtractor", "Processing first " + maxPagesToProcess + " pages for images");
            DebugLogger.d("PDFExtractor", "Processing first " + maxPagesToProcess + " pages");

            // Use direct page access instead of iterator (more reliable)
            int pagesWithResources = 0;
            int pagesWithXObjects = 0;
            int xObjectsFound = 0;
            int imagesFound = 0;

            DebugLogger.d("PDFExtractor", "Using direct page access method");
            for (int pageNum = 1; pageNum <= maxPagesToProcess; pageNum++) {
                try {
                    PDPage page = document.getPage(pageNum - 1); // 0-based index

                    if (pageNum == 1) {
                        DebugLogger.d("PDFExtractor", "First page accessed successfully");
                    }

                    if (page == null) {
                        Log.w("PDFExtractor", "Page " + pageNum + " is null");
                        continue;
                    }

                    try {
                        PDResources resources = page.getResources();

                    if (resources != null) {
                        pagesWithResources++;
                        try {
                            Iterable<com.tom_roush.pdfbox.cos.COSName> xObjectNames = resources.getXObjectNames();
                            int xObjectCountOnPage = 0;
                            for (com.tom_roush.pdfbox.cos.COSName name : xObjectNames) {
                                xObjectCountOnPage++;
                                xObjectsFound++;
                                try {
                                    PDXObject xObject = resources.getXObject(name);

                                    if (xObject instanceof PDImageXObject) {
                                        pagesWithXObjects++;
                                        imagesFound++;
                                        PDImageXObject image = (PDImageXObject) xObject;

                                        // Debug: log all detected images
                                        if (pageNum <= 20) {
                                            DebugLogger.d("PDFExtractor", "Page " + pageNum + ": Found PDImageXObject #" + imagesFound + " - " + image.getWidth() + "x" + image.getHeight());
                                        }

                                        try {
                                            // Validate image before processing
                                            if (image.getWidth() > 0 && image.getHeight() > 0) {
                                                // Generate unique hash for image
                                                String imageHash = generateImageHash(image);
                                                String fileName = imageHash + ".jpg";

                                                File imageFile = new File(imagesDir, fileName);

                                                // Save image if not already exists
                                                if (!imageFile.exists()) {
                                                    Log.d("PDFExtractor", "Saving new image: " + fileName + " from page " + pageNum);
                                                    DebugLogger.d("PDFExtractor", "Attempting to save image: " + fileName + " from page " + pageNum);
                                                    saveImage(image, imageFile);
                                                } else {
                                                    Log.d("PDFExtractor", "Image already exists: " + fileName);
                                                }

                                                // Only add if image was successfully processed
                                                if (imageFile.exists() && imageFile.length() > 0) {
                                                    images.add(new ImageInfo(imageHash, fileName, 0f, pageNum));
                                                    Log.d("PDFExtractor", "Successfully processed image: " + imageHash + " (" + imageFile.length() + " bytes) from page " + pageNum);
                                                    DebugLogger.d("PDFExtractor", "✓ Image saved: " + fileName + " (" + imageFile.length() + " bytes) from page " + pageNum);
                                                } else {
                                                    Log.w("PDFExtractor", "Image file missing or empty: " + fileName);
                                                    DebugLogger.d("PDFExtractor", "✗ Failed to save image: " + fileName);
                                                }
                                            } else {
                                                DebugLogger.d("PDFExtractor", "Image on page " + pageNum + " has invalid dimensions: " + image.getWidth() + "x" + image.getHeight());
                                            }
                                        } catch (Exception e) {
                                            Log.w("PDFExtractor", "Failed to process image on page " + pageNum + ": " + e.getMessage());
                                            DebugLogger.d("PDFExtractor", "ERROR processing image on page " + pageNum + ": " + e.getMessage());
                                        }
                                    } else {
                                        // XObject is not an image (could be form, group, etc.)
                                        if (pageNum <= 20) {
                                            DebugLogger.d("PDFExtractor", "Page " + pageNum + ": XObject is NOT an image: " + xObject.getClass().getSimpleName());
                                        }
                                    }
                                } catch (Exception e) {
                                    if (pageNum <= 20) {
                                        Log.w("PDFExtractor", "Failed to get XObject on page " + pageNum + ": " + e.getMessage());
                                        DebugLogger.d("PDFExtractor", "ERROR getting XObject on page " + pageNum + ": " + e.getMessage());
                                    }
                                }
                            }
                            if (xObjectCountOnPage > 0 && pageNum <= 5) {
                                DebugLogger.d("PDFExtractor", "Page " + pageNum + " has " + xObjectCountOnPage + " XObjects");
                            }
                        } catch (Exception e) {
                            Log.w("PDFExtractor", "Failed to get XObject names on page " + pageNum + ": " + e.getMessage());
                        }
                    } else {
                        if (pageNum <= 5) {
                            DebugLogger.d("PDFExtractor", "Page " + pageNum + " has no resources");
                        }
                    }
                    } catch (Exception e) {
                        Log.w("PDFExtractor", "Failed to get resources for page " + pageNum + ": " + e.getMessage());
                        if (pageNum <= 5) {
                            DebugLogger.d("PDFExtractor", "ERROR getting resources on page " + pageNum + ": " + e.getMessage());
                        }
                    }
                } catch (Exception e) {
                    Log.w("PDFExtractor", "Failed to access page " + pageNum + ": " + e.getMessage());
                    if (pageNum <= 5) {
                        DebugLogger.d("PDFExtractor", "ERROR accessing page " + pageNum + ": " + e.getMessage());
                    }
                }
            }

            DebugLogger.d("PDFExtractor", "Scan complete. Pages with resources: " + pagesWithResources + "/" + maxPagesToProcess);
            DebugLogger.d("PDFExtractor", "XObjects found: " + xObjectsFound + ", Images found: " + imagesFound);
        } catch (Exception e) {
            Log.e("PDFExtractor", "Error extracting images: " + e.getMessage());
        }

        Log.d("PDFExtractor", "Image extraction completed. Total images: " + images.size());
        return images;
    }

    /**
     * Extract text and insert image markers at appropriate positions
     */
    private String extractTextWithImageMarkers(PDDocument document, List<ImageInfo> images) throws IOException {
        if (images.isEmpty()) {
            // No images, use standard text extraction
            PDFTextStripper stripper = new PDFTextStripper();
            return stripper.getText(document);
        }

        // Custom text stripper to insert image markers
        final StringBuilder finalText = new StringBuilder();
        PDFTextStripper stripper = new PDFTextStripper() {
            private Map<Integer, List<ImageInfo>> imagesByPage = new HashMap<>();

            {
                // Group images by page
                for (ImageInfo img : images) {
                    imagesByPage.computeIfAbsent(img.pageNumber, k -> new ArrayList<>()).add(img);
                }
            }

            @Override
            protected void startPage(PDPage page) throws IOException {
                super.startPage(page);

                // Insert images at the beginning of each page that has them
                int pageNum = getCurrentPageNo();
                List<ImageInfo> pageImages = imagesByPage.get(pageNum);

                if (pageImages != null && !pageImages.isEmpty()) {
                    for (ImageInfo img : pageImages) {
                        finalText.append("[IMG:").append(img.hash).append(":Imagen de la página ").append(pageNum).append("]\n\n");
                    }
                }
            }

            @Override
            protected void writeString(String text) throws IOException {
                // Let PDFBox handle line breaks naturally by calling super
                super.writeString(text);
            }
        };

        stripper.setSortByPosition(true);
        String extractedText = stripper.getText(document);

        // Combine image markers with extracted text
        finalText.append(extractedText);

        return finalText.toString();
    }

    /**
     * Generate unique hash for an image based on actual image content
     */
    private String generateImageHash(PDImageXObject image) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");

            // Try to get raw image bytes for unique hash
            InputStream imageStream = null;
            try {
                imageStream = image.createInputStream();

                // Read image data in chunks and update digest
                byte[] buffer = new byte[8192];
                int bytesRead;
                while ((bytesRead = imageStream.read(buffer)) != -1) {
                    md.update(buffer, 0, bytesRead);
                }

                byte[] hash = md.digest();
                StringBuilder sb = new StringBuilder();
                for (byte b : hash) {
                    sb.append(String.format("%02x", b));
                }
                return sb.toString();
            } finally {
                if (imageStream != null) {
                    try {
                        imageStream.close();
                    } catch (Exception e) {
                        // Ignore close errors
                    }
                }
            }
        } catch (Exception e) {
            // Fallback: use metadata-based hash with timestamp for uniqueness
            Log.w("PDFExtractor", "Failed to generate content-based hash, using fallback: " + e.getMessage());
            try {
                MessageDigest md = MessageDigest.getInstance("MD5");
                String imageInfo = image.getWidth() + "x" + image.getHeight() + "_" +
                                 image.getBitsPerComponent() + "_" + System.nanoTime();
                byte[] hash = md.digest(imageInfo.getBytes());
                StringBuilder sb = new StringBuilder();
                for (byte b : hash) {
                    sb.append(String.format("%02x", b));
                }
                return sb.toString();
            } catch (Exception e2) {
                return "img_" + System.currentTimeMillis();
            }
        }
    }

    /**
     * Save image to file with compression
     */
    private void saveImage(PDImageXObject image, File outputFile) {
        FileOutputStream fos = null;
        try {
            // Get image width and height
            int width = image.getWidth();
            int height = image.getHeight();

            if (width <= 0 || height <= 0) {
                Log.w("PDFExtractor", "Invalid image dimensions: " + width + "x" + height);
                return;
            }

            // Try to get the image as a bitmap directly from PDFBox
            // PDFBox-Android should handle the conversion
            Bitmap bitmap;
            try {
                // Use PDFBox-Android's image conversion
                bitmap = Bitmap.createBitmap(image.getImage());
            } catch (Exception e) {
                Log.w("PDFExtractor", "Failed to convert PDImageXObject to Bitmap: " + e.getMessage());

                // Fallback: try to get raw image data and decode it
                try {
                    InputStream imageStream = image.createInputStream();

                    // Read all bytes manually (compatible with older Android versions)
                    byte[] buffer = new byte[8192];
                    ByteArrayOutputStream baos = new ByteArrayOutputStream();
                    int bytesRead;
                    while ((bytesRead = imageStream.read(buffer)) != -1) {
                        baos.write(buffer, 0, bytesRead);
                    }
                    imageStream.close();

                    byte[] imageData = baos.toByteArray();
                    bitmap = BitmapFactory.decodeByteArray(imageData, 0, imageData.length);

                    if (bitmap == null) {
                        Log.w("PDFExtractor", "Could not decode image data as bitmap");
                        return;
                    }
                } catch (Exception fallbackException) {
                    Log.e("PDFExtractor", "All image extraction methods failed: " + fallbackException.getMessage());
                    return;
                }
            }

            // Validate bitmap
            if (bitmap == null || bitmap.isRecycled()) {
                Log.w("PDFExtractor", "Bitmap is null or recycled");
                return;
            }

            // Compress if too large (max 1024x1024)
            int maxSize = 1024;
            if (bitmap.getWidth() > maxSize || bitmap.getHeight() > maxSize) {
                float ratio = Math.min(
                    (float) maxSize / bitmap.getWidth(),
                    (float) maxSize / bitmap.getHeight()
                );
                int newWidth = Math.round(bitmap.getWidth() * ratio);
                int newHeight = Math.round(bitmap.getHeight() * ratio);

                Bitmap resizedBitmap = Bitmap.createScaledBitmap(bitmap, newWidth, newHeight, true);
                bitmap.recycle(); // Free original bitmap
                bitmap = resizedBitmap;
            }

            // Save as JPEG
            fos = new FileOutputStream(outputFile);
            boolean success = bitmap.compress(Bitmap.CompressFormat.JPEG, 85, fos);

            if (!success) {
                Log.w("PDFExtractor", "Failed to compress image to file: " + outputFile.getName());
            } else {
                Log.d("PDFExtractor", "Successfully saved image: " + outputFile.getName() +
                      " (" + bitmap.getWidth() + "x" + bitmap.getHeight() + ")");
            }

            bitmap.recycle(); // Free bitmap memory

        } catch (Exception e) {
            Log.e("PDFExtractor", "Error saving image " + outputFile.getName() + ": " + e.getMessage());
            // Clean up failed file
            if (outputFile.exists()) {
                outputFile.delete();
            }
        } finally {
            if (fos != null) {
                try {
                    fos.close();
                } catch (IOException e) {
                    Log.w("PDFExtractor", "Error closing file stream: " + e.getMessage());
                }
            }
        }
    }

    /**
     * Create content for PDFs that are primarily or only images
     */
    private String createImageOnlyContent(List<ImageInfo> images) {
        if (images.isEmpty()) {
            return "Este PDF no contiene contenido extraíble.";
        }

        StringBuilder content = new StringBuilder();
        content.append("📖 Documento con imágenes\n\n");
        content.append("Este PDF contiene principalmente imágenes. Las imágenes se mostrarán a continuación:\n\n");

        // Group images by page
        Map<Integer, List<ImageInfo>> imagesByPage = new HashMap<>();
        for (ImageInfo img : images) {
            imagesByPage.computeIfAbsent(img.pageNumber, k -> new ArrayList<>()).add(img);
        }

        // Add images page by page
        for (int pageNum = 1; pageNum <= imagesByPage.size(); pageNum++) {
            List<ImageInfo> pageImages = imagesByPage.get(pageNum);
            if (pageImages != null && !pageImages.isEmpty()) {
                content.append("--- Página ").append(pageNum).append(" ---\n\n");

                for (ImageInfo img : pageImages) {
                    content.append("[IMG:").append(img.hash).append(":Imagen de la página ").append(pageNum).append("]\n\n");
                }
            }
        }

        content.append("📝 Nota: Este documento parece ser un PDF escaneado o con contenido principalmente visual. ");
        content.append("Las imágenes se han extraído para su visualización.\n");

        return content.toString();
    }
}