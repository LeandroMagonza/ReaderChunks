package com.leandromg.readerchunks;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.util.Log;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.ArrayAdapter;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.ImageView;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.SwitchCompat;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.progressindicator.LinearProgressIndicator;

import java.io.File;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class SentenceReaderActivity extends AppCompatActivity implements BufferManager.BufferLoadListener {

    private TextView tvSentence;
    private TextView tvParagraphProgress;
    private TextView tvSentenceProgress;
    private MaterialButton btnPrevious;
    private MaterialButton btnNext;
    private ImageButton btnBack;
    private ImageButton btnFontSettings;
    private ImageButton btnTTSPlayStop;
    private View ttsControlBar;
    private View scrollSpeedContainer;
    private ImageButton btnScrollSpeedDown;
    private ImageButton btnScrollSpeedUp;
    private TextView tvScrollSpeed;
    private LinearProgressIndicator progressBar;
    private View dividerParagraph;
    private ProgressBar progressCircle;
    private TextView tvProgressPercentage;
    private ScrollView scrollView;
    private LinearLayout imageContainer;

    private BookCacheManager cacheManager;
    private BufferManager bufferManager;
    private ExecutorService executor;
    private Book currentBook;
    private int currentIndex = 0;
    private boolean isLoading = false;
    private GestureDetector gestureDetector;
    private ThemeManager themeManager;
    private SettingsManager settingsManager;
    private LanguageManager languageManager;
    private SettingsDialogManager settingsDialogManager;
    private TTSManager ttsManager;

    // Current reading position (managed by BufferManager)
    private int currentParagraphIndex = 0;
    private int currentSentenceIndex = 0;

    // Reading mode toggle
    private boolean isFullParagraphMode = false;

    // TTS control variables
    private boolean isTTSReady = false;
    private boolean isPendingTTSSpeak = false;
    private String pendingTTSText = null;
    private boolean isTTSTemporarilyStopped = false; // For play/stop button

    // TTS sentence queue for paragraph mode
    private List<String> ttsSentenceQueue = new ArrayList<>();
    private int currentTTSSentenceIndex = 0;

    // Auto-scroll control variables
    private float scrollSpeed = 1.0f; // Speed levels 0.5-3.0 with 0.1 increments
    private Handler scrollHandler = new Handler();
    private Runnable scrollRunnable;
    private boolean isAutoScrolling = false;
    private boolean isScrollEnabled = true; // Can be toggled by clicking speed number
    private boolean isManualScrollActive = false; // For manual scroll activation

    // Navigation configuration variables
    private boolean isButtonNavigationEnabled = true;
    private boolean isSwipeHorizontalEnabled = true;
    private boolean isSwipeVerticalEnabled = true;
    private boolean isTapHorizontalEnabled = false;
    private boolean isTapVerticalEnabled = false;
    private boolean isBookCompleted = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        // Initialize language, theme and settings before setting content view
        languageManager = new LanguageManager(this);
        languageManager.applyStoredLanguage();

        themeManager = new ThemeManager(this);
        themeManager.applyTheme();
        settingsManager = new SettingsManager(this);
        settingsDialogManager = new SettingsDialogManager(this, settingsManager, languageManager);

        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_sentence_reader);

        // Initialize debug logger
        DebugLogger.init(this);

        initViews();
        applySettings();
        setupManagers();
        setupTTS();
        loadBook();
        setupClickListeners();
        setupGestureDetector();
    }

    private void initViews() {
        tvSentence = findViewById(R.id.tvSentence);
        tvParagraphProgress = findViewById(R.id.tvParagraphProgress);
        tvSentenceProgress = findViewById(R.id.tvSentenceProgress);
        btnPrevious = findViewById(R.id.btnPrevious);
        btnNext = findViewById(R.id.btnNext);
        btnBack = findViewById(R.id.btnBack);
        btnFontSettings = findViewById(R.id.btnFontSettings);
        btnTTSPlayStop = findViewById(R.id.btnTTSPlayStop);
        ttsControlBar = findViewById(R.id.ttsControlBar);
        scrollSpeedContainer = findViewById(R.id.scrollSpeedContainer);
        btnScrollSpeedDown = findViewById(R.id.btnScrollSpeedDown);
        btnScrollSpeedUp = findViewById(R.id.btnScrollSpeedUp);
        tvScrollSpeed = findViewById(R.id.tvScrollSpeed);

        // Initialize scroll speed display
        updateScrollSpeedDisplay();
        progressBar = findViewById(R.id.progressBar);
        dividerParagraph = findViewById(R.id.dividerParagraph);
        progressCircle = findViewById(R.id.progressCircle);
        tvProgressPercentage = findViewById(R.id.tvProgressPercentage);
        scrollView = findViewById(R.id.scrollView);

        // Get the LinearLayout that contains the TextView
        imageContainer = (LinearLayout) tvSentence.getParent();
    }

    private void setupManagers() {
        cacheManager = new BookCacheManager(this);
        bufferManager = new BufferManager(cacheManager, settingsManager, this);
        executor = Executors.newSingleThreadExecutor();
    }

    private void setupTTS() {
        ttsManager = new TTSManager(this, new TTSManager.TTSListener() {
            @Override
            public void onTTSReady() {
                runOnUiThread(() -> {
                    isTTSReady = true;
                    // Apply current settings
                    ttsManager.setEnabled(settingsManager.isTTSEnabled());
                    ttsManager.setSpeechRate(settingsManager.getTTSSpeechRate());
                    ttsManager.setPitch(settingsManager.getTTSPitch());

                    // Update button icon based on TTS state
                    updateTTSButtonIcon();

                    // If there was pending text to speak, speak it now
                    if (isPendingTTSSpeak && pendingTTSText != null) {
                        speakCurrentText();
                        isPendingTTSSpeak = false;
                        pendingTTSText = null;
                    }
                });
            }

            @Override
            public void onTTSFinished() {
                runOnUiThread(() -> {
                    // Handle TTS completion
                    if (settingsManager.isTTSEnabled() && !isTTSTemporarilyStopped) {

                        if (isFullParagraphMode && !ttsSentenceQueue.isEmpty()) {
                            // In paragraph mode with sentence queue
                            currentTTSSentenceIndex++;

                            if (currentTTSSentenceIndex < ttsSentenceQueue.size()) {
                                // More sentences in current paragraph - speak next immediately
                                speakNextSentenceInQueue();
                                return;
                            } else {
                                // Finished all sentences in paragraph - clear queue and proceed to next paragraph
                                ttsSentenceQueue.clear();
                                currentTTSSentenceIndex = 0;
                                stopAutoScroll();
                            }
                        }

                        // Auto-scroll to next sentence/paragraph if enabled
                        if (settingsManager.isTTSAutoScrollEnabled()) {
                            int delay = getAutoScrollDelay();
                            if (delay == 0) {
                                // Immediate advance for character limit cuts
                                nextSentence();
                            } else {
                                scrollView.postDelayed(() -> {
                                    nextSentence();
                                }, delay);
                            }
                        }
                    }
                });
            }

            @Override
            public void onTTSError() {
                runOnUiThread(() -> {
                    // Show brief error message
                    Toast.makeText(SentenceReaderActivity.this,
                                 "Error de síntesis de voz", Toast.LENGTH_SHORT).show();
                });
            }
        });
    }


    private void loadBook() {
        Intent intent = getIntent();
        String bookId = intent.getStringExtra("book_id");

        DebugLogger.d("SentenceReaderActivity", "=== LOAD BOOK START ===");
        DebugLogger.d("SentenceReaderActivity", "bookId: " + bookId);

        if (bookId == null) {
            DebugLogger.d("SentenceReaderActivity", "ERROR: bookId is null!");
            Toast.makeText(this, getString(R.string.error_book_not_found), Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        executor.execute(() -> {
            try {
                DebugLogger.d("SentenceReaderActivity", "Loading book meta...");
                currentBook = cacheManager.loadBookMeta(bookId);
                currentParagraphIndex = currentBook.getCurrentPosition();
                int savedCharPosition = currentBook.getCurrentCharPosition();

                DebugLogger.d("SentenceReaderActivity", "Book meta loaded: title=" + currentBook.getTitle());
                DebugLogger.d("SentenceReaderActivity", "Total paragraphs: " + currentBook.getTotalSentences());
                DebugLogger.d("SentenceReaderActivity", "Current position: " + currentParagraphIndex);
                DebugLogger.d("SentenceReaderActivity", "Saved char position: " + savedCharPosition);

                runOnUiThread(() -> {
                    // Load saved reading mode
                    isFullParagraphMode = currentBook.isFullParagraphMode();
                    DebugLogger.d("SentenceReaderActivity", "Reading mode: " + (isFullParagraphMode ? "PARAGRAPH" : "SENTENCE"));

                    // Initialize buffer with both paragraph and character position
                    DebugLogger.d("SentenceReaderActivity", "Initializing buffer manager...");
                    try {
                        bufferManager.initializeWithCharPosition(bookId, currentBook.getTotalSentences(),
                                                               currentParagraphIndex, savedCharPosition, this);
                        DebugLogger.d("SentenceReaderActivity", "Buffer manager initialized successfully");

                        DebugLogger.d("SentenceReaderActivity", "Calling updateDisplay...");
                        updateDisplay();
                        DebugLogger.d("SentenceReaderActivity", "=== LOAD BOOK COMPLETE ===");
                    } catch (Exception e) {
                        DebugLogger.d("SentenceReaderActivity", "CRASH in buffer initialization: " + e.getMessage());
                        DebugLogger.d("SentenceReaderActivity", "Stack trace: " + Log.getStackTraceString(e));
                        throw e;
                    }
                });

            } catch (Exception e) {
                DebugLogger.d("SentenceReaderActivity", "CRASH in loadBook: " + e.getMessage());
                DebugLogger.d("SentenceReaderActivity", "Stack trace: " + Log.getStackTraceString(e));
                runOnUiThread(() -> {
                    Toast.makeText(this, getString(R.string.error_loading_book, e.getMessage()), Toast.LENGTH_SHORT).show();
                    finish();
                });
            }
        });
    }

    private void setupClickListeners() {
        btnPrevious.setOnClickListener(v -> previousSentence());
        btnNext.setOnClickListener(v -> nextSentence());
        btnBack.setOnClickListener(v -> finish());
        btnFontSettings.setOnClickListener(v -> {
            settingsDialogManager.setSettingsChangeListener(() -> {
                applySettings();
                refreshCurrentContent();
                updateTTSButtonIcon(); // Always update TTS button when settings change
            });

            // Set current reading mode and setup reading mode change listener
            settingsDialogManager.setCurrentReadingMode(isFullParagraphMode);
            settingsDialogManager.setReadingModeChangeListener(this::toggleReadingMode);

            // Set up debug logs listener
            settingsDialogManager.setDebugLogsListener(this::showDebugLogsDialog);

            settingsDialogManager.show();
        });
        btnTTSPlayStop.setOnClickListener(v -> toggleTTSPlayStop());
        tvScrollSpeed.setOnClickListener(v -> toggleScrollEnabled());
        btnScrollSpeedDown.setOnClickListener(v -> decreaseScrollSpeed());
        btnScrollSpeedUp.setOnClickListener(v -> increaseScrollSpeed());
    }

    private void setupGestureDetector() {
        gestureDetector = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            private static final int SWIPE_THRESHOLD = 100;
            private static final int SWIPE_VELOCITY_THRESHOLD = 100;

            @Override
            public boolean onFling(MotionEvent e1, MotionEvent e2, float velocityX, float velocityY) {
                if (e1 == null || e2 == null) {
                    return false;
                }

                float diffY = e2.getY() - e1.getY();
                float diffX = e2.getX() - e1.getX();

                // Check horizontal swipe first
                if (Math.abs(diffX) > Math.abs(diffY)) {
                    if (isSwipeHorizontalEnabled && Math.abs(diffX) > SWIPE_THRESHOLD && Math.abs(velocityX) > SWIPE_VELOCITY_THRESHOLD) {
                        if (diffX > 0) {
                            // Right swipe - previous sentence/paragraph
                            previousSentence();
                        } else {
                            // Left swipe - next sentence/paragraph
                            nextSentence();
                        }
                        return true;
                    }
                } else {
                    // Check vertical swipe
                    if (isSwipeVerticalEnabled && Math.abs(diffY) > SWIPE_THRESHOLD && Math.abs(velocityY) > SWIPE_VELOCITY_THRESHOLD) {
                        if (diffY < 0) {
                            // Upward swipe - next sentence/paragraph
                            nextSentence();
                        } else {
                            // Downward swipe - previous sentence/paragraph
                            previousSentence();
                        }
                        return true;
                    }
                }
                return false;
            }

            @Override
            public boolean onSingleTapUp(MotionEvent e) {
                if (!isTapHorizontalEnabled && !isTapVerticalEnabled) {
                    return false;
                }

                float x = e.getX();
                float y = e.getY();
                int screenWidth = getResources().getDisplayMetrics().widthPixels;
                int screenHeight = getResources().getDisplayMetrics().heightPixels;

                // Define tap zones (20% from each edge)
                float horizontalZone = screenWidth * 0.2f;
                float verticalZone = screenHeight * 0.2f;

                // Check horizontal tap zones
                if (isTapHorizontalEnabled) {
                    if (x < horizontalZone) {
                        // Left tap - previous sentence/paragraph
                        previousSentence();
                        return true;
                    } else if (x > screenWidth - horizontalZone) {
                        // Right tap - next sentence/paragraph
                        nextSentence();
                        return true;
                    }
                }

                // Check vertical tap zones
                if (isTapVerticalEnabled) {
                    if (y < verticalZone) {
                        // Top tap - previous sentence/paragraph
                        previousSentence();
                        return true;
                    } else if (y > screenHeight - verticalZone) {
                        // Bottom tap - next sentence/paragraph
                        nextSentence();
                        return true;
                    }
                }

                return false;
            }
        });

        // Set up touch listener for ScrollView to handle gestures
        scrollView.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                // Let gesture detector handle the event first
                if (gestureDetector.onTouchEvent(event)) {
                    return true;
                }
                // If not a swipe gesture, let ScrollView handle it normally
                return false;
            }
        });

        // Set up scroll listener to save progress based on scroll position in paragraph mode
        scrollView.getViewTreeObserver().addOnScrollChangedListener(new ViewTreeObserver.OnScrollChangedListener() {
            private long lastScrollTime = 0;

            @Override
            public void onScrollChanged() {
                if (isFullParagraphMode) {
                    // Debounce scroll events - only save every 500ms
                    long currentTime = System.currentTimeMillis();
                    if (currentTime - lastScrollTime > 500) {
                        lastScrollTime = currentTime;
                        saveProgressAsync();
                    }
                }
            }
        });
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (gestureDetector.onTouchEvent(event)) {
            return true;
        }
        return super.onTouchEvent(event);
    }

    private void previousSentence() {
        if (isLoading) return;

        // Stop current TTS and clear queue
        if (ttsManager != null) {
            ttsManager.stop();
        }
        clearTTSQueue();

        if (isFullParagraphMode) {
            // In paragraph mode, navigate to previous paragraph
            if (bufferManager.moveToPreviousParagraph()) {
                updateDisplay();
                resetScrollPosition();
                saveProgressAsync();
                // Speak new content if TTS is enabled
                speakCurrentText();
            }
        } else {
            // In sentence mode, navigate to previous sentence
            if (bufferManager.moveToPreviousSentence()) {
                updateDisplay();
                resetScrollPosition();
                saveProgressAsync();
                // Speak new content if TTS is enabled
                speakCurrentText();
            }
        }
    }

    private void nextSentence() {
        if (currentBook == null || isLoading) return;

        // Stop current TTS and clear queue
        if (ttsManager != null) {
            ttsManager.stop();
        }
        clearTTSQueue();

        if (isFullParagraphMode) {
            // In paragraph mode, navigate to next paragraph
            if (bufferManager.moveToNextParagraph()) {
                updateDisplay();
                resetScrollPosition();
                saveProgressAsync();
                // Speak new content if TTS is enabled
                speakCurrentText();
            } else {
                showCompletionDialog();
            }
        } else {
            // In sentence mode, navigate to next sentence
            if (bufferManager.moveToNextSentence()) {
                updateDisplay();
                resetScrollPosition();
                saveProgressAsync();
                // Speak new content if TTS is enabled
                speakCurrentText();
            } else {
                showCompletionDialog();
            }
        }
    }

    private void resetScrollPosition() {
        if (scrollView != null) {
            scrollView.scrollTo(0, 0);
        }
    }

    private void restoreScrollPosition() {
        if (scrollView == null || tvSentence == null || !isFullParagraphMode) {
            return;
        }

        // Wait for layout to be complete before restoring scroll
        tvSentence.getViewTreeObserver().addOnGlobalLayoutListener(new ViewTreeObserver.OnGlobalLayoutListener() {
            @Override
            public void onGlobalLayout() {
                tvSentence.getViewTreeObserver().removeOnGlobalLayoutListener(this);

                try {
                    // Get saved character position (relative to paragraph)
                    int savedCharPosition = currentBook.getCurrentCharPosition();

                    // Get paragraph text to validate position
                    String paragraphText = bufferManager.getCurrentParagraphText();
                    if (paragraphText == null) return;

                    // Ensure saved position is within paragraph bounds
                    int relativeCharPosition = Math.max(0, Math.min(savedCharPosition, paragraphText.length() - 1));

                    if (relativeCharPosition <= 5) { // Avoid tiny scrolls
                        scrollView.scrollTo(0, 0);
                        return;
                    }

                    // Use same logic as scrollToCharPosition but without the +85 buffer
                    float scrollPercent = Math.min(100f, (relativeCharPosition * 100f) / paragraphText.length());

                    // Calculate scroll position after layout is complete
                    int maxScrollY = Math.max(0, tvSentence.getHeight() - scrollView.getHeight());
                    int scrollY = (int) (maxScrollY * scrollPercent / 100f);

                    // Post again to ensure layout is fully settled
                    scrollView.post(() -> {
                        scrollView.smoothScrollTo(0, scrollY);
                    });

                } catch (Exception e) {
                    // If restoration fails, stay at top
                    scrollView.scrollTo(0, 0);
                }
            }
        });
    }

    private int estimateCharactersBeforeCurrentSentence(String paragraphText) {
        try {
            int currentSentenceIndex = bufferManager.getCurrentSentenceIndex();
            if (currentSentenceIndex <= 0) {
                return 0;
            }

            // Simple estimation: split by sentence and count characters
            // This is a rough approximation
            String[] sentences = paragraphText.split("[.!?]+\\s*");
            int charCount = 0;

            for (int i = 0; i < currentSentenceIndex && i < sentences.length; i++) {
                charCount += sentences[i].length();
                if (i < sentences.length - 1) {
                    charCount += 2; // Approximate for punctuation and space
                }
            }

            return charCount;
        } catch (Exception e) {
            return 0;
        }
    }

    private int calculateScrollBasedCharPosition() {
        if (scrollView == null || tvSentence == null || !isFullParagraphMode) {
            return bufferManager.getCurrentCharPosition();
        }

        try {
            // Get current scroll position
            int scrollY = scrollView.getScrollY();
            int maxScrollY = Math.max(1, tvSentence.getHeight() - scrollView.getHeight());

            // If not scrollable, return beginning of paragraph
            if (maxScrollY <= 1) {
                return 0;
            }

            // Calculate scroll percentage with bounds check
            float scrollPercent = Math.max(0.0f, Math.min(1.0f, (float)scrollY / maxScrollY));

            // Get paragraph text
            String paragraphText = bufferManager.getCurrentParagraphText();
            if (paragraphText == null || paragraphText.isEmpty()) {
                return 0;
            }

            // Calculate target character based on scroll percentage
            // Use conservative calculation to avoid jumps
            int targetChar = (int)(paragraphText.length() * scrollPercent);

            // Ensure character position is within bounds
            return Math.max(0, Math.min(targetChar, paragraphText.length() - 1));

        } catch (Exception e) {
            // If calculation fails, return safe fallback
            return 0;
        }
    }

    private int getFirstVisibleSentenceIndex() {
        if (scrollView == null || tvSentence == null || !isFullParagraphMode) {
            return bufferManager.getCurrentSentenceIndex();
        }

        try {
            // Get current scroll position
            int scrollY = scrollView.getScrollY();
            int maxScrollY = Math.max(1, tvSentence.getHeight() - scrollView.getHeight());

            // Calculate scroll percentage
            float scrollPercent = Math.min(1.0f, (float)scrollY / maxScrollY);

            // Special case: if we're near the end, show one of the last sentences
            String paragraphText = bufferManager.getCurrentParagraphText();
            if (paragraphText == null) return bufferManager.getCurrentSentenceIndex();

            // Get total number of sentences in this paragraph
            int totalSentences = bufferManager.getCurrentParagraphSentenceCount();

            if (scrollPercent >= 0.95f && totalSentences > 3) {
                // Near the end - show 3rd to last sentence so there's content visible
                return totalSentences - 3;
            }

            // Calculate target character based on scroll percentage
            int targetChar = (int)(paragraphText.length() * scrollPercent);

            // Find which sentence contains this character
            int sentenceIndex = bufferManager.findSentenceIndexForCharPosition(targetChar);

            return Math.max(0, sentenceIndex);

        } catch (Exception e) {
            return bufferManager.getCurrentSentenceIndex();
        }
    }

    /**
     * Check if text contains image markers and process them
     */
    private String processImageMarkers(String text) {
        if (text == null || !text.contains("[IMG:")) {
            // Clear any existing images when no markers present
            clearImages();
            return text;
        }

        // Clear existing images first
        clearImages();

        DebugLogger.d("SentenceReaderActivity", "Processing image markers in text: " + text.substring(0, Math.min(100, text.length())));

        try {
            StringBuilder processedText = new StringBuilder();
            int currentPos = 0;

            while (currentPos < text.length()) {
                int markerStart = text.indexOf("[IMG:", currentPos);

                if (markerStart == -1) {
                    // No more markers, append rest of text
                    processedText.append(text.substring(currentPos));
                    break;
                }

                // Append text before marker
                if (markerStart > currentPos) {
                    processedText.append(text.substring(currentPos, markerStart));
                }

                // Find end of marker
                int markerEnd = text.indexOf("]", markerStart);
                if (markerEnd == -1) {
                    // Malformed marker, skip rest
                    DebugLogger.d("SentenceReaderActivity", "WARNING: Malformed image marker, missing ]");
                    processedText.append(text.substring(markerStart));
                    break;
                }

                // Extract marker content: [IMG:hash:description]
                String marker = text.substring(markerStart, markerEnd + 1);
                DebugLogger.d("SentenceReaderActivity", "Found marker: " + marker);

                // Parse marker: [IMG:hash:description]
                String markerContent = marker.substring(5, marker.length() - 1); // Remove [IMG: and ]
                String[] parts = markerContent.split(":", 2); // Split into hash and description

                if (parts.length >= 1) {
                    String imageHash = parts[0].trim();
                    String altText = parts.length > 1 ? parts[1].trim() : "Imagen";

                    DebugLogger.d("SentenceReaderActivity", "Parsed - Hash: " + imageHash + ", Alt: " + altText);

                    // Add image to container
                    addImageToContainer(imageHash, altText);
                } else {
                    DebugLogger.d("SentenceReaderActivity", "WARNING: Could not parse marker: " + marker);
                }

                // Move past this marker
                currentPos = markerEnd + 1;
            }

            DebugLogger.d("SentenceReaderActivity", "Processed text length: " + processedText.length());
            return processedText.toString();

        } catch (Exception e) {
            DebugLogger.d("SentenceReaderActivity", "ERROR in processImageMarkers: " + e.getMessage());
            Log.e("SentenceReader", "Error processing image markers", e);
            // Return original text if processing fails
            return text;
        }
    }

    /**
     * Add image to the container
     */
    private void addImageToContainer(String imageHash, String altText) {
        try {
            DebugLogger.d("SentenceReaderActivity", "Adding image to container: " + imageHash);

            // Get book directory
            String bookId = getIntent().getStringExtra("book_id");
            if (bookId == null) {
                DebugLogger.d("SentenceReaderActivity", "ERROR: bookId is null in addImageToContainer");
                return;
            }

            // Use bookId directly - it's already the correct hash from BookCacheManager
            File imageFile = new File(getFilesDir(), "books/" + bookId + "/images/" + imageHash + ".jpg");

            DebugLogger.d("SentenceReaderActivity", "Image file path: " + imageFile.getAbsolutePath());
            DebugLogger.d("SentenceReaderActivity", "Image file exists: " + imageFile.exists());

            if (!imageFile.exists()) {
                // Image file doesn't exist, show placeholder text
                DebugLogger.d("SentenceReaderActivity", "Image file not found, showing placeholder");
                TextView placeholderText = new TextView(this);
                placeholderText.setText("[Imagen: " + altText + "]");
                placeholderText.setTextAlignment(TextView.TEXT_ALIGNMENT_CENTER);
                placeholderText.setPadding(16, 8, 16, 8);
                placeholderText.setTextColor(getColor(R.color.text_secondary));
                placeholderText.setTextSize(14);

                imageContainer.addView(placeholderText);
                DebugLogger.d("SentenceReaderActivity", "Placeholder added successfully");
                return;
            }

            // Create ImageView with robust error handling
            ImageView imageView = new ImageView(this);
            Bitmap bitmap = null;

            try {
                DebugLogger.d("SentenceReaderActivity", "Decoding image file...");
                // Load image from file with error handling
                bitmap = BitmapFactory.decodeFile(imageFile.getAbsolutePath());

                if (bitmap != null) {
                    DebugLogger.d("SentenceReaderActivity", "Bitmap decoded successfully: " + bitmap.getWidth() + "x" + bitmap.getHeight());
                    imageView.setImageBitmap(bitmap);
                    imageView.setScaleType(ImageView.ScaleType.FIT_CENTER);
                    imageView.setAdjustViewBounds(true);

                    // Set layout parameters
                    LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    );
                    params.setMargins(16, 16, 16, 16);
                    imageView.setLayoutParams(params);

                    // Add click listener for zoom (with final bitmap reference)
                    final Bitmap finalBitmap = bitmap;
                    imageView.setOnClickListener(v -> showImageZoom(finalBitmap, altText));

                    // Add image view to container (at the end)
                    imageContainer.addView(imageView);
                    DebugLogger.d("SentenceReaderActivity", "ImageView added successfully to container");
                } else {
                    // Bitmap decode failed, show placeholder
                    DebugLogger.d("SentenceReaderActivity", "Bitmap decode returned null");
                    showImagePlaceholder(altText + " (Error al cargar imagen)");
                }

            } catch (Exception e) {
                // Image loading crashed, show error placeholder and log
                Log.e("SentenceReader", "Error loading image " + imageFile.getAbsolutePath() + ": " + e.getMessage());
                showImagePlaceholder(altText + " (Imagen corrupta)");
            } catch (OutOfMemoryError e) {
                // Out of memory error, show placeholder and log
                Log.e("SentenceReader", "Out of memory loading image " + imageFile.getAbsolutePath());
                showImagePlaceholder(altText + " (Imagen demasiado grande)");
            }

        } catch (Exception e) {
            Log.e("SentenceReader", "Error loading image: " + e.getMessage());
        }
    }

    /**
     * Clear all images from container
     */
    private void clearImages() {
        if (imageContainer == null || tvSentence == null) return;

        try {
            DebugLogger.d("SentenceReaderActivity", "Clearing images, container has " + imageContainer.getChildCount() + " children");

            // Remove all children except tvSentence
            int childCount = imageContainer.getChildCount();
            for (int i = childCount - 1; i >= 0; i--) {
                View child = imageContainer.getChildAt(i);
                if (child != tvSentence) {
                    imageContainer.removeViewAt(i);
                    DebugLogger.d("SentenceReaderActivity", "Removed child at index " + i);
                }
            }

            DebugLogger.d("SentenceReaderActivity", "Images cleared, container now has " + imageContainer.getChildCount() + " children");
        } catch (Exception e) {
            DebugLogger.d("SentenceReaderActivity", "Error clearing images: " + e.getMessage());
            Log.e("SentenceReader", "Error clearing images: " + e.getMessage());
        }
    }

    /**
     * Show image in zoom dialog with error handling
     */
    private void showImageZoom(Bitmap bitmap, String altText) {
        try {
            if (bitmap == null || bitmap.isRecycled()) {
                Toast.makeText(this, "No se puede mostrar la imagen", Toast.LENGTH_SHORT).show();
                return;
            }

            AlertDialog.Builder builder = new AlertDialog.Builder(this);

            ImageView zoomImageView = new ImageView(this);
            zoomImageView.setImageBitmap(bitmap);
            zoomImageView.setScaleType(ImageView.ScaleType.FIT_CENTER);
            zoomImageView.setAdjustViewBounds(true);

            builder.setView(zoomImageView);
            builder.setTitle(altText);
            builder.setPositiveButton("Cerrar", null);

            AlertDialog dialog = builder.create();
            dialog.show();

        } catch (Exception e) {
            Log.e("SentenceReader", "Error showing image zoom: " + e.getMessage());
            Toast.makeText(this, "Error al mostrar la imagen", Toast.LENGTH_SHORT).show();
        }
    }

    /**
     * Show image placeholder when image cannot be loaded
     */
    private void showImagePlaceholder(String errorText) {
        try {
            DebugLogger.d("SentenceReaderActivity", "Showing image placeholder: " + errorText);
            TextView placeholderText = new TextView(this);
            placeholderText.setText("[Imagen: " + errorText + "]");
            placeholderText.setTextAlignment(TextView.TEXT_ALIGNMENT_CENTER);
            placeholderText.setPadding(16, 8, 16, 8);
            placeholderText.setTextColor(getColor(R.color.text_secondary));
            placeholderText.setTextSize(14);
            placeholderText.setBackgroundColor(getColor(android.R.color.transparent));

            // Set layout parameters
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            );
            params.setMargins(16, 8, 16, 8);
            placeholderText.setLayoutParams(params);

            imageContainer.addView(placeholderText);
            DebugLogger.d("SentenceReaderActivity", "Placeholder added successfully");
        } catch (Exception e) {
            DebugLogger.d("SentenceReaderActivity", "Error showing placeholder: " + e.getMessage());
            Log.e("SentenceReader", "Error showing placeholder: " + e.getMessage());
        }
    }

    /**
     * Generate book hash - same as in PDFTextExtractorImpl
     */
    private String generateBookHash(String bookId) {
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("MD5");
            byte[] hash = md.digest(bookId.getBytes());
            StringBuilder sb = new StringBuilder();
            for (byte b : hash) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            return String.valueOf(bookId.hashCode());
        }
    }

    private void updateDisplay() {
        DebugLogger.d("SentenceReaderActivity", "updateDisplay() called");

        if (currentBook == null) {
            DebugLogger.d("SentenceReaderActivity", "ERROR: currentBook is null in updateDisplay!");
            return;
        }

        DebugLogger.d("SentenceReaderActivity", "Current book: " + currentBook.getTitle());
        DebugLogger.d("SentenceReaderActivity", "Reading mode: " + (isFullParagraphMode ? "PARAGRAPH" : "SENTENCE"));

        if (isFullParagraphMode) {
            // Display full paragraph
            DebugLogger.d("SentenceReaderActivity", "Getting current paragraph text...");
            String currentParagraph = bufferManager.getCurrentParagraphText();

            if (currentParagraph == null) {
                DebugLogger.d("SentenceReaderActivity", "ERROR: currentParagraph is null!");
                tvSentence.setText("Cargando...");
                return;
            }

            DebugLogger.d("SentenceReaderActivity", "Paragraph text length: " + currentParagraph.length());
            DebugLogger.d("SentenceReaderActivity", "Paragraph preview: " + currentParagraph.substring(0, Math.min(100, currentParagraph.length())));

            if (currentParagraph.startsWith("Error:")) {
                DebugLogger.d("SentenceReaderActivity", "ERROR in paragraph text: " + currentParagraph);
                tvSentence.setText("Cargando...");
                return;
            }

            // Additional safety check for empty paragraphs
            currentParagraph = currentParagraph.trim();
            if (currentParagraph.isEmpty()) {
                DebugLogger.d("SentenceReaderActivity", "WARNING: Paragraph is empty after trim");
                tvSentence.setText("Párrafo vacío");
                return;
            }

            // Process image markers first
            DebugLogger.d("SentenceReaderActivity", "Processing image markers...");
            String processedText = processImageMarkers(currentParagraph);
            DebugLogger.d("SentenceReaderActivity", "Image markers processed, text length: " + (processedText != null ? processedText.length() : "null"));

            // Apply bionic reading based on mode
            if (settingsManager != null) {
                BionicTextProcessor.BionicMode bionicMode = settingsManager.getBionicReadingMode();
                if (bionicMode != BionicTextProcessor.BionicMode.OFF) {
                    tvSentence.setText(BionicTextProcessor.process(processedText, bionicMode), TextView.BufferType.SPANNABLE);
                } else {
                    tvSentence.setText(processedText);
                }
            } else {
                tvSentence.setText(processedText);
            }

            // Restore scroll position based on character position
            restoreScrollPosition();
        } else {
            // Display current sentence (bite-size mode)
            DebugLogger.d("SentenceReaderActivity", "Getting current sentence...");
            String currentSentence = bufferManager.getCurrentSentence();
            DebugLogger.d("SentenceReaderActivity", "Got sentence, length: " + (currentSentence != null ? currentSentence.length() : "null"));

            if (currentSentence == null) {
                DebugLogger.d("SentenceReaderActivity", "ERROR: currentSentence is null!");
                tvSentence.setText("Cargando...");
                return;
            }

            if (currentSentence.startsWith("Error:")) {
                DebugLogger.d("SentenceReaderActivity", "ERROR in sentence: " + currentSentence);
                // Handle error cases
                tvSentence.setText("Cargando...");
                return;
            }

            // Additional safety check for empty sentences
            currentSentence = currentSentence.trim();
            if (currentSentence.isEmpty()) {
                DebugLogger.d("SentenceReaderActivity", "WARNING: Sentence is empty, skipping to next");
                // If sentence is empty, move to next sentence
                nextSentence();
                return;
            }

            DebugLogger.d("SentenceReaderActivity", "Sentence preview: " + currentSentence.substring(0, Math.min(100, currentSentence.length())));

            // Process image markers first
            DebugLogger.d("SentenceReaderActivity", "Processing image markers for sentence...");
            String processedText = processImageMarkers(currentSentence);
            DebugLogger.d("SentenceReaderActivity", "Image markers processed");

            // Apply bionic reading based on mode
            DebugLogger.d("SentenceReaderActivity", "Applying bionic reading...");
            if (settingsManager != null) {
                BionicTextProcessor.BionicMode bionicMode = settingsManager.getBionicReadingMode();
                if (bionicMode != BionicTextProcessor.BionicMode.OFF) {
                    tvSentence.setText(BionicTextProcessor.process(processedText, bionicMode), TextView.BufferType.SPANNABLE);
                } else {
                    tvSentence.setText(processedText);
                }
            } else {
                tvSentence.setText(processedText);
            }
            DebugLogger.d("SentenceReaderActivity", "Text set successfully");
        }

        // Update current positions from buffer manager
        currentParagraphIndex = bufferManager.getCurrentParagraphIndex();
        currentSentenceIndex = bufferManager.getCurrentSentenceIndex();

        // Update book object for real-time percentage calculation
        currentBook.setCurrentPosition(currentParagraphIndex);

        // Update currentCharPosition in real-time for consistent progress calculation
        if (isFullParagraphMode) {
            // In paragraph mode, use scroll-based calculation if scrolled, otherwise use beginning
            int scrollBasedCharPosition = calculateScrollBasedCharPosition();
            currentBook.setCurrentCharPosition(scrollBasedCharPosition);
        } else {
            // In sentence mode, use current sentence position
            currentBook.setCurrentCharPosition(bufferManager.getCurrentCharPosition());
        }

        // Show paragraph divider only in sentence mode at end of paragraphs
        if (isFullParagraphMode) {
            dividerParagraph.setVisibility(View.GONE);
        } else {
            boolean showDivider = (currentSentenceIndex == bufferManager.getCurrentParagraphSentenceCount() - 1) &&
                                 (currentParagraphIndex < currentBook.getTotalSentences() - 1);
            dividerParagraph.setVisibility(showDivider ? View.VISIBLE : View.GONE);
        }

        // Update paragraph progress text
        String paragraphText = getString(R.string.progress_format, currentParagraphIndex + 1, currentBook.getTotalSentences());
        tvParagraphProgress.setText(paragraphText);

        // Update sentence progress text (only in sentence mode)
        if (isFullParagraphMode) {
            tvSentenceProgress.setVisibility(View.GONE);
        } else {
            if (bufferManager.getCurrentParagraphSentenceCount() > 1) {
                String sentenceText = "(" + (currentSentenceIndex + 1) + "/" + bufferManager.getCurrentParagraphSentenceCount() + ")";
                tvSentenceProgress.setText(sentenceText);
                tvSentenceProgress.setVisibility(View.VISIBLE);
            } else {
                tvSentenceProgress.setVisibility(View.GONE);
            }
        }

        // Update circular progress with precise calculation
        double bookProgress = currentBook.getPreciseProgressPercentage(cacheManager);
        int progressValue = (int) Math.round(bookProgress);
        progressCircle.setProgress(progressValue);
        String percentageText = String.format(Locale.getDefault(), "%.1f%%", bookProgress);
        tvProgressPercentage.setText(percentageText);

        // Update progress bar - only show in sentence mode
        if (isFullParagraphMode) {
            progressBar.setVisibility(View.GONE);
        } else {
            progressBar.setVisibility(View.VISIBLE);
            progressBar.setMax(bufferManager.getCurrentParagraphSentenceCount());
            progressBar.setProgress(currentSentenceIndex + 1);
        }

        // Update button states
        boolean hasPrevious = !bufferManager.isAtBeginningOfBook();
        boolean hasNext = !bufferManager.isAtEndOfBook();

        btnPrevious.setEnabled(hasPrevious && !isLoading);
        btnNext.setEnabled(hasNext && !isLoading);

        // Change button text for last sentence/paragraph
        if (bufferManager.isAtEndOfBook()) {
            btnNext.setText("Finalizar");
        } else {
            btnNext.setText(getString(R.string.next));
        }

        // Update scroll controls visibility based on content height
        // Use a post to ensure the text view has been laid out
        tvSentence.post(() -> {
            updateScrollControlsVisibility();
            // Auto-start scroll if enabled and content needs scrolling
            if (isScrollEnabled && hasVerticalScroll() && !isAutoScrolling) {
                startManualScroll();
            }
        });
    }

    private void toggleReadingMode(boolean newIsFullParagraphMode) {
        if (newIsFullParagraphMode == isFullParagraphMode) {
            // No change needed
            return;
        }

        if (isFullParagraphMode) {
            // Currently in paragraph mode, switching to sentence mode
            // Find the first visible sentence based on scroll position
            int visibleSentenceIndex = getFirstVisibleSentenceIndex();

            // Set the BufferManager to that sentence
            bufferManager.setCurrentSentenceIndex(visibleSentenceIndex);

            // Get the character position of that sentence for saving
            int sentenceCharPosition = bufferManager.getCurrentCharPosition();
            currentBook.setCurrentCharPosition(sentenceCharPosition);

            // Toast.makeText(this, "Párrafo→Oración: oración " + (visibleSentenceIndex + 1) + " (char " + sentenceCharPosition + ")", Toast.LENGTH_SHORT).show();
        } else {
            // Currently in sentence mode, switching to paragraph mode
            // Get current sentence and calculate its middle position for better centering
            int currentSentenceIndex = bufferManager.getCurrentSentenceIndex();

            ParagraphSentences sentences = bufferManager.getCurrentParagraphSentences();
            if (sentences != null) {
                int sentenceStart = sentences.getSentenceStart(currentSentenceIndex);
                int sentenceEnd = sentences.getSentenceEnd(currentSentenceIndex);
                int sentenceMiddle = (sentenceStart + sentenceEnd) / 2;

                currentBook.setCurrentCharPosition(sentenceMiddle);
                scrollToCharPosition(sentenceMiddle);

                // Toast.makeText(this, "Oración→Párrafo: oración " + (currentSentenceIndex + 1) + " (char " + sentenceMiddle + ")", Toast.LENGTH_SHORT).show();
            } else {
                // Fallback to current position
                int currentCharPosition = bufferManager.getCurrentCharPosition();
                currentBook.setCurrentCharPosition(currentCharPosition);
                scrollToCharPosition(currentCharPosition);

                // Toast.makeText(this, "Oración→Párrafo: char " + currentCharPosition, Toast.LENGTH_SHORT).show();
            }
        }

        // Set the new mode
        isFullParagraphMode = newIsFullParagraphMode;

        // Stop current TTS and clear queue
        if (ttsManager != null) {
            ttsManager.stop();
        }
        clearTTSQueue();

        // Update display immediately - no reloading needed
        updateDisplay();

        // Save progress
        saveProgressAsync();

        // Update TTS button and scroll controls visibility
        updateTTSButtonIcon();

        // Speak new content if TTS is enabled
        speakCurrentText();
    }

    private void setSentenceFromCharPosition(int charPosition) {
        // Use BufferManager to find which sentence contains this character position
        bufferManager.setCharacterPosition(charPosition);
    }

    private void scrollToCharPosition(int charPosition) {
        if (scrollView == null || tvSentence == null) {
            return;
        }

        // Wait for layout to be complete before calculating scroll
        tvSentence.getViewTreeObserver().addOnGlobalLayoutListener(new ViewTreeObserver.OnGlobalLayoutListener() {
            @Override
            public void onGlobalLayout() {
                tvSentence.getViewTreeObserver().removeOnGlobalLayoutListener(this);

                try {
                    String paragraphText = bufferManager.getCurrentParagraphText();
                    if (paragraphText == null || paragraphText.isEmpty()) return;

                    // Calculate scroll percentage directly from character position
                    // Use exact percentage - no adjustment to avoid bias
                    float scrollPercent = Math.min(100f, (charPosition * 100f) / paragraphText.length());

                    // Calculate scroll position after layout is complete
                    int maxScrollY = Math.max(0, tvSentence.getHeight() - scrollView.getHeight());
                    int scrollY = (int) (maxScrollY * scrollPercent / 100f);

                    // Post again to ensure layout is fully settled
                    scrollView.post(() -> {
                        scrollView.smoothScrollTo(0, scrollY);
                        // Toast.makeText(SentenceReaderActivity.this, "Scroll: " + (int)scrollPercent + "% → " + scrollY + "px (max:" + maxScrollY + ")", Toast.LENGTH_SHORT).show();
                    });

                } catch (Exception e) {
                    // If calculation fails, stay at current position
                }
            }
        });
    }

    private void showCompletionDialog() {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        View dialogView = getLayoutInflater().inflate(R.layout.dialog_completion, null);
        builder.setView(dialogView);
        builder.setCancelable(false);

        AlertDialog dialog = builder.create();

        MaterialButton btnContinuar = dialogView.findViewById(R.id.btnContinuar);
        MaterialButton btnVolverInicio = dialogView.findViewById(R.id.btnVolverInicio);

        btnContinuar.setOnClickListener(v -> {
            // Marcar libro como completado al continuar leyendo después del final
            markBookAsCompleted();
            dialog.dismiss();
        });

        btnVolverInicio.setOnClickListener(v -> {
            // Marcar libro como 100% completado cuando vuelve al inicio
            markBookAsCompleted();
            finish();
        });

        dialog.show();
    }

    private void markBookAsCompleted() {
        if (currentBook != null) {
            // Marcar como completado: última posición + 1 para indicar que se pasó del final
            currentBook.setCurrentPosition(currentBook.getTotalSentences());
            currentBook.setCurrentCharPosition(Integer.MAX_VALUE); // Marcador especial para 100%
            isBookCompleted = true; // Activar bandera para evitar sobrescritura

            // Guardar inmediatamente de forma síncrona para asegurar que se guarde
            try {
                cacheManager.saveBookMeta(currentBook);
            } catch (Exception e) {
                // Log error but continue
            }

            // Actualizar display para mostrar 100%
            updateDisplay();
        }
    }

    private void saveProgressAsync() {
        if (currentBook == null || isBookCompleted) return; // No guardar si el libro está completado

        executor.execute(() -> {
            try {
                // Position is already updated in updateDisplay(), so we just need to save
                currentBook.setLastReadDate(new Date());
                currentBook.setFullParagraphMode(isFullParagraphMode); // Guardar modo de lectura
                cacheManager.saveBookMeta(currentBook);
            } catch (Exception e) {
                // Log error but don't interrupt reading
            }
        });
    }

    @Override
    public void onBufferLoaded() {
        runOnUiThread(() -> {
            isLoading = false;
            updateDisplay();

            // Save progress after buffer loads to persist the mode switch
            saveProgressAsync();

            // Auto-start TTS if enabled
            if (settingsManager.isTTSEnabled()) {
                speakCurrentText();
            }
        });
    }

    @Override
    public void onBufferError(String error) {
        runOnUiThread(() -> {
            isLoading = false;
            Toast.makeText(this, getString(R.string.error_loading_buffer, error), Toast.LENGTH_SHORT).show();
        });
    }

    @Override
    public void onBackPressed() {
        saveProgressAsync();
        new AlertDialog.Builder(this)
                .setTitle(getString(R.string.exit_reading_title))
                .setMessage(getString(R.string.exit_reading_message))
                .setPositiveButton(getString(R.string.save_and_exit), (dialog, which) -> {
                    super.onBackPressed();
                })
                .setNegativeButton(getString(R.string.continue_reading_dialog), null)
                .show();
    }

    @Override
    protected void onPause() {
        super.onPause();
        // Stop TTS when activity is paused
        if (ttsManager != null) {
            ttsManager.stop();
        }
        saveProgressAsync();
    }

    private void applySettings() {
        if (settingsManager == null || tvSentence == null) return;

        // Apply font size
        float fontSize = settingsManager.getFontSize();
        tvSentence.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, fontSize);

        // Apply line spacing (lineSpacingExtra)
        float lineSpacing = settingsManager.getLineSpacing();
        tvSentence.setLineSpacing(lineSpacing, 1.0f);

        // Apply horizontal padding to the container
        View container = findViewById(R.id.sentenceContainer);
        if (container != null) {
            int paddingHorizontal = (int) android.util.TypedValue.applyDimension(
                android.util.TypedValue.COMPLEX_UNIT_DIP,
                settingsManager.getPaddingHorizontal(),
                getResources().getDisplayMetrics()
            );
            container.setPadding(paddingHorizontal, container.getPaddingTop(),
                               paddingHorizontal, container.getPaddingBottom());
        }

        // Apply TTS settings immediately
        if (ttsManager != null && isTTSReady) {
            ttsManager.setEnabled(settingsManager.isTTSEnabled());
            ttsManager.setSpeechRate(settingsManager.getTTSSpeechRate());
            ttsManager.setPitch(settingsManager.getTTSPitch());
            ttsManager.setLanguage(languageManager.getCurrentLanguage());
        }

        // Load navigation settings
        loadNavigationSettings();

        // Refresh text display with current content to apply bionic reading if needed
        updateDisplay();
    }

    private void loadNavigationSettings() {
        if (settingsManager == null) return;

        isButtonNavigationEnabled = settingsManager.isNavigationButtonsEnabled();
        isSwipeHorizontalEnabled = settingsManager.isNavigationSwipeHorizontalEnabled();
        isSwipeVerticalEnabled = settingsManager.isNavigationSwipeVerticalEnabled();
        isTapHorizontalEnabled = settingsManager.isNavigationTapHorizontalEnabled();
        isTapVerticalEnabled = settingsManager.isNavigationTapVerticalEnabled();

        // Update button visibility
        updateNavigationButtonsVisibility();
    }

    private void updateNavigationButtonsVisibility() {
        if (btnPrevious != null && btnNext != null) {
            int visibility = isButtonNavigationEnabled ? View.VISIBLE : View.GONE;
            btnPrevious.setVisibility(visibility);
            btnNext.setVisibility(visibility);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Reapply settings when returning from settings screen
        applySettings();
        // Update TTS button icon
        updateTTSButtonIcon();
        // Reload paragraphs if sentence length settings might have changed
        reloadCurrentParagraphIfNeeded();
    }

    private void reloadCurrentParagraphIfNeeded() {
        if (bufferManager != null && currentBook != null) {
            // Force reload of current paragraph buffer with new sentence length settings
            bufferManager.reloadCurrentParagraph();
            updateDisplay();
        }
    }

    private void refreshCurrentContent() {
        if (bufferManager != null && currentBook != null) {
            // Refresh current content after settings change
            bufferManager.reloadCurrentParagraph();
            updateDisplay();
        }
    }

    private void toggleTTSPlayStop() {
        if (!settingsManager.isTTSEnabled()) {
            return; // This shouldn't happen as button is hidden when TTS is disabled
        }

        if (isTTSTemporarilyStopped) {
            // Currently stopped, start playing
            isTTSTemporarilyStopped = false;
            updateTTSPlayStopButton();
            // Restart current sentence/paragraph
            speakCurrentText();
        } else {
            // Currently playing, stop
            isTTSTemporarilyStopped = true;
            updateTTSPlayStopButton();
            if (ttsManager != null) {
                ttsManager.stop();
            }
            clearTTSQueue();
        }
    }

    private void speakCurrentText() {
        if (ttsManager == null || !settingsManager.isTTSEnabled() || isTTSTemporarilyStopped) {
            return;
        }

        String textToSpeak;
        if (isFullParagraphMode) {
            // In paragraph mode, split into sentences and queue them
            textToSpeak = bufferManager.getCurrentParagraphText();
            if (textToSpeak != null && !textToSpeak.trim().isEmpty() &&
                !textToSpeak.startsWith("Error:") && !textToSpeak.equals("Cargando...")) {

                // Split paragraph into sentences and start TTS queue
                ttsSentenceQueue = splitParagraphIntoSentences(textToSpeak);
                currentTTSSentenceIndex = 0;

                if (!ttsSentenceQueue.isEmpty()) {
                    speakNextSentenceInQueue();
                }
            }
            return; // Don't proceed with single text TTS
        } else {
            textToSpeak = bufferManager.getCurrentSentence();
        }

        if (textToSpeak == null || textToSpeak.trim().isEmpty() ||
            textToSpeak.startsWith("Error:") || textToSpeak.equals("Cargando...")) {
            return;
        }

        if (isTTSReady) {
            ttsManager.speakText(textToSpeak);
        } else {
            // TTS not ready yet, store for later
            isPendingTTSSpeak = true;
            pendingTTSText = textToSpeak;
        }
    }

    private List<String> splitParagraphIntoSentences(String paragraphText) {
        List<String> sentences = new ArrayList<>();
        if (paragraphText == null || paragraphText.trim().isEmpty()) {
            return sentences;
        }

        // Split by sentence endings: . ! ?
        // Use regex to split but keep delimiters
        String[] parts = paragraphText.split("(?<=[.!?])\\s+");

        for (String part : parts) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) {
                // Skip very short "sentences" that are likely abbreviations
                if (trimmed.length() > 3) {
                    sentences.add(trimmed);
                }
            }
        }

        // If no sentences were found, add the whole paragraph as one sentence
        if (sentences.isEmpty()) {
            sentences.add(paragraphText.trim());
        }

        return sentences;
    }

    private void speakNextSentenceInQueue() {
        if (ttsSentenceQueue.isEmpty() || currentTTSSentenceIndex >= ttsSentenceQueue.size()) {
            // Queue is empty or finished
            return;
        }

        // Start auto-scroll when beginning first sentence of paragraph
        if (currentTTSSentenceIndex == 0) {
            startAutoScroll();
        }

        String sentenceToSpeak = ttsSentenceQueue.get(currentTTSSentenceIndex);
        if (isTTSReady) {
            ttsManager.speakText(sentenceToSpeak);
        } else {
            // TTS not ready yet, store for later
            isPendingTTSSpeak = true;
            pendingTTSText = sentenceToSpeak;
        }
    }

    private void clearTTSQueue() {
        ttsSentenceQueue.clear();
        currentTTSSentenceIndex = 0;
        stopAutoScroll();
    }

    // Auto-scroll functionality for TTS paragraph mode
    private void increaseScrollSpeed() {
        if (scrollSpeed < 3.0f) {
            scrollSpeed += 0.1f;
            isScrollEnabled = true; // Enable scroll when changing speed
            updateScrollSpeedDisplay();

            // Start manual scroll if not already scrolling
            if (!isAutoScrolling) {
                startManualScroll();
            } else {
                // If already scrolling, restart with new speed
                stopAutoScroll();
                if (isManualScrollActive) {
                    startManualScroll();
                } else {
                    startAutoScroll();
                }
            }
        }
    }

    private void decreaseScrollSpeed() {
        if (scrollSpeed > 0.5f) {
            scrollSpeed -= 0.1f;
            isScrollEnabled = true; // Enable scroll when changing speed
            updateScrollSpeedDisplay();

            // Start manual scroll if not already scrolling
            if (!isAutoScrolling) {
                startManualScroll();
            } else {
                // If already scrolling, restart with new speed
                stopAutoScroll();
                if (isManualScrollActive) {
                    startManualScroll();
                } else {
                    startAutoScroll();
                }
            }
        }
    }

    private void toggleScrollEnabled() {
        isScrollEnabled = !isScrollEnabled;
        updateScrollSpeedDisplay();

        if (!isScrollEnabled && isAutoScrolling) {
            stopAutoScroll();
        } else if (isScrollEnabled && !isAutoScrolling && hasVerticalScroll()) {
            // Start manual scroll when re-enabling
            startManualScroll();
        }
    }

    private void startManualScroll() {
        if (!hasVerticalScroll()) {
            return;
        }

        isManualScrollActive = true;
        startAutoScroll(); // Reuse the same scroll logic
    }

    private void stopManualScroll() {
        isManualScrollActive = false;
        stopAutoScroll();
    }

    private void startAutoScroll() {
        // Don't start auto-scroll if already scrolling or no vertical scroll available
        if (isAutoScrolling || !hasVerticalScroll()) {
            return;
        }

        isAutoScrolling = true;
        scrollRunnable = new Runnable() {
            @Override
            public void run() {
                if (isAutoScrolling && scrollView != null) {
                    // Only check isScrollEnabled for manual scroll, not TTS auto-scroll
                    boolean allowScroll = isManualScrollActive ? isScrollEnabled : true;

                    if (allowScroll) {
                        // Calculate smooth scroll amount (1-3 pixels per frame for smoothness)
                        int scrollAmount = Math.max(1, Math.round(scrollSpeed * 2));
                        scrollView.scrollBy(0, scrollAmount);
                    }

                    // Fixed 16ms delay (60 FPS) for smooth scrolling
                    scrollHandler.postDelayed(this, 16);
                }
            }
        };
        scrollHandler.postDelayed(scrollRunnable, 100); // Initial delay
    }

    private void stopAutoScroll() {
        isAutoScrolling = false;
        if (scrollHandler != null && scrollRunnable != null) {
            scrollHandler.removeCallbacks(scrollRunnable);
        }
    }

    private boolean hasVerticalScroll() {
        if (scrollView == null || tvSentence == null) {
            return false;
        }

        // Check if the content height is greater than the visible area
        int contentHeight = tvSentence.getHeight();
        int scrollViewHeight = scrollView.getHeight();

        // Account for padding
        int paddingTop = scrollView.getPaddingTop();
        int paddingBottom = scrollView.getPaddingBottom();
        int availableHeight = scrollViewHeight - paddingTop - paddingBottom;

        return contentHeight > availableHeight;
    }

    private void updateScrollSpeedDisplay() {
        if (tvScrollSpeed != null) {
            if (isScrollEnabled) {
                tvScrollSpeed.setText(String.format("%.1f", scrollSpeed));
                tvScrollSpeed.setAlpha(1.0f); // Normal opacity
            } else {
                tvScrollSpeed.setText("OFF");
                tvScrollSpeed.setAlpha(0.6f); // Dimmed when disabled
            }
        }
    }

    private void updateScrollControlsVisibility() {
        if (scrollSpeedContainer != null) {
            // Show controls when there's vertical scroll content, regardless of TTS/mode
            boolean showScrollControls = hasVerticalScroll();
            scrollSpeedContainer.setVisibility(showScrollControls ? View.VISIBLE : View.GONE);

            // If no scroll is available and auto scroll was active, stop it
            if (!showScrollControls && isAutoScrolling) {
                stopAutoScroll();
            }

            // Also show TTS control bar if scroll controls are visible
            if (ttsControlBar != null) {
                boolean showTTSBar = settingsManager.isTTSEnabled() || showScrollControls;
                ttsControlBar.setVisibility(showTTSBar ? View.VISIBLE : View.GONE);
            }
        }
    }

    // Temporarily disabled language configuration to avoid TTS errors
    /*
    private void setupTTSLanguageForCurrentText(String text) {
        // Language configuration disabled for stability
    }
    */

    private void showTTSSettingsDialog() {
        // This method is deprecated - using unified settings instead
        // Just close the dialog for now
        return;

        /*
        SwitchCompat switchTTSEnabled = dialogView.findViewById(R.id.switchTTSEnabled);
        SwitchCompat switchAutoScroll = dialogView.findViewById(R.id.switchAutoScroll);
        ImageButton btnTTSSpeedDown = dialogView.findViewById(R.id.btnTTSSpeedDown);
        ImageButton btnTTSSpeedUp = dialogView.findViewById(R.id.btnTTSSpeedUp);
        TextView tvTTSSpeed = dialogView.findViewById(R.id.tvTTSSpeed);
        TextView tvSpeedValue = dialogView.findViewById(R.id.tvSpeedValue);
        Spinner spinnerLanguage = dialogView.findViewById(R.id.spinnerLanguage);
        MaterialButton btnCancel = dialogView.findViewById(R.id.btnCancel);
        MaterialButton btnSave = dialogView.findViewById(R.id.btnSave);

        // Language section is now hidden in XML layout

        // Set current values
        switchTTSEnabled.setChecked(settingsManager.isTTSEnabled());
        switchAutoScroll.setChecked(settingsManager.isTTSAutoScrollEnabled());

        // Configure speed control (range 0.5 to 4.0)
        float currentSpeed = settingsManager.getTTSSpeechRate();
        int seekBarProgress = (int) ((currentSpeed - 0.5f) / 0.1f); // Convert 0.5-4.0 to 0-35
        seekBarSpeed.setProgress(seekBarProgress);
        updateSpeedText(tvSpeedValue, currentSpeed);

        // Speed change listener
        seekBarSpeed.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser) {
                    float speed = 0.5f + (progress * 0.1f); // Convert 0-35 to 0.5-4.0
                    updateSpeedText(tvSpeedValue, speed);
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {}

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {}
        });

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setView(dialogView)
                .setCancelable(true)
                .create();

        btnCancel.setOnClickListener(v -> dialog.dismiss());

        btnSave.setOnClickListener(v -> {
            // Save settings
            boolean ttsEnabled = switchTTSEnabled.isChecked();
            boolean autoScrollEnabled = switchAutoScroll.isChecked();
            float speed = 0.5f + (seekBarSpeed.getProgress() * 0.1f); // Convert 0-35 to 0.5-4.0

            settingsManager.setTTSEnabled(ttsEnabled);
            settingsManager.setTTSAutoScrollEnabled(autoScrollEnabled);
            settingsManager.setTTSSpeechRate(speed);

            // Apply TTS settings immediately
            if (ttsManager != null) {
                ttsManager.setEnabled(ttsEnabled);
                ttsManager.setSpeechRate(speed);
                ttsManager.setPitch(settingsManager.getTTSPitch());
                if (!ttsEnabled) {
                    ttsManager.stop(); // Stop if disabled
                } else {
                    // If enabled, speak current text
                    speakCurrentText();
                }
            }

            // Update button icon
            updateTTSButtonIcon();

            dialog.dismiss();

            // Show feedback
            String message = ttsEnabled ?
                    getString(R.string.tts_enabled_message) :
                    getString(R.string.tts_disabled_message);
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
        });

        dialog.show();
        */
    }

    private void updateSpeedText(TextView tvSpeedValue, float speed) {
        String speedText;
        if (speed < 0.7f) {
            speedText = getString(R.string.slow);
        } else if (speed > 2.5f) {
            speedText = "Muy rápido";
        } else if (speed > 1.3f) {
            speedText = getString(R.string.fast);
        } else {
            speedText = getString(R.string.normal_speed);
        }
        speedText += " (" + String.format("%.1fx", speed) + ")";
        tvSpeedValue.setText(speedText);
    }


    private String getCurrentDisplayText() {
        if (isFullParagraphMode) {
            return bufferManager.getCurrentParagraphText();
        } else {
            return bufferManager.getCurrentSentence();
        }
    }

    // Temporarily disabled language spinner to avoid TTS errors
    /*
    private void setupLanguageSpinner(Spinner spinnerLanguage) {
        // Language spinner disabled for stability
    }
    */


    // Temporarily disabled language loading to avoid TTS errors
    /*
    private void loadSavedLanguage() {
        // Language loading disabled for stability
    }
    */

    // Temporarily disabled preloading to simplify TTS
    /*
    private void preloadNextText() {
        // Preloading disabled for stability
    }
    */

    private void updateTTSButtonIcon() {
        // Update play/stop button and container visibility
        if (ttsControlBar != null && btnTTSPlayStop != null) {
            boolean ttsEnabled = settingsManager.isTTSEnabled();
            ttsControlBar.setVisibility(ttsEnabled ? View.VISIBLE : View.GONE);
            if (ttsEnabled) {
                // Reset temporary stop state when TTS is re-enabled
                isTTSTemporarilyStopped = false;
                updateTTSPlayStopButton();
            }
        }

        // Update auto-scroll controls visibility (when vertical scroll is available)
        updateScrollControlsVisibility();
    }

    private void updateTTSPlayStopButton() {
        if (btnTTSPlayStop != null) {
            if (isTTSTemporarilyStopped) {
                btnTTSPlayStop.setImageResource(R.drawable.ic_play);
                btnTTSPlayStop.setContentDescription("Play TTS");
            } else {
                btnTTSPlayStop.setImageResource(R.drawable.ic_stop);
                btnTTSPlayStop.setContentDescription("Stop TTS");
            }
        }
    }

    private int getAutoScrollDelay() {
        if (isFullParagraphMode) {
            // En modo párrafo, siempre hay cambio de párrafo
            return 1000; // 1 segundo para cambio de párrafo
        } else {
            // En modo bite-size, usar pausas inteligentes basadas en el tipo de corte
            SentenceEndType endType = getCurrentSentenceEndType();

            // Debug logging para diagnosticar delays no deseados
            String currentText = bufferManager.getCurrentSentence();
            String textPreview = currentText != null ? currentText.substring(0, Math.min(50, currentText.length())) : "null";
            Log.d("TTS_DELAY", "EndType: " + endType + " | Text: " + textPreview + "...");

            switch(endType) {
                case PARAGRAPH_END:
                    Log.d("TTS_DELAY", "Using PARAGRAPH_END delay: 800ms (optimized)");
                    return 800; // Pausa para fin de párrafo - reducida para mejor flujo
                case SENTENCE_END:
                    Log.d("TTS_DELAY", "Using SENTENCE_END delay: 200ms (optimized)");
                    return 200;  // Pausa breve para punto final (.!?) - optimizada
                case SOFT_BREAK:
                    Log.d("TTS_DELAY", "Using SOFT_BREAK delay: 0ms");
                    return 0;    // Inmediato para cortes suaves (, ; :)
                case CHARACTER_LIMIT:
                    Log.d("TTS_DELAY", "Using CHARACTER_LIMIT delay: 0ms");
                    return 0;    // Inmediato para límite de caracteres - SIN DELAY
                default:
                    Log.d("TTS_DELAY", "Using default delay: 0ms");
                    return 0;    // Default to immediate (no pause)
            }
        }
    }

    private SentenceEndType getCurrentSentenceEndType() {
        try {
            ParagraphSentences currentParagraphSentences = bufferManager.getCurrentParagraphSentences();
            if (currentParagraphSentences != null) {
                int currentSentenceIndex = bufferManager.getCurrentSentenceIndex();
                return currentParagraphSentences.getSentenceEndType(currentSentenceIndex);
            }
        } catch (Exception e) {
            // Fallback if any error occurs
        }
        return SentenceEndType.CHARACTER_LIMIT; // Default fallback
    }

    private boolean willNextSentenceChangeParagraph() {
        try {
            int currentParagraph = bufferManager.getCurrentParagraphIndex();
            int currentSentence = bufferManager.getCurrentSentenceIndex();
            int paragraphSentenceCount = bufferManager.getCurrentParagraphSentenceCount();

            // Si estamos en la última oración del párrafo actual
            if (currentSentence >= paragraphSentenceCount - 1) {
                // Y no estamos en el último párrafo del libro
                return currentParagraph < currentBook.getTotalSentences() - 1;
            }
            return false;
        } catch (Exception e) {
            return false;
        }
    }


    private void showDebugLogsDialog() {
        try {
            Log.d("SentenceReader", "showDebugLogsDialog() called");
            DebugLogger.d("SentenceReaderActivity", "Opening debug logs dialog...");

            AlertDialog.Builder builder = new AlertDialog.Builder(this);
            View dialogView = getLayoutInflater().inflate(R.layout.dialog_debug_logs, null);
            builder.setView(dialogView);

            AlertDialog dialog = builder.create();

            TextView tvDebugLogs = dialogView.findViewById(R.id.tvDebugLogs);
            Button btnClearLogs = dialogView.findViewById(R.id.btnClearLogs);
            Button btnRefreshLogs = dialogView.findViewById(R.id.btnRefreshLogs);
            Button btnCloseDebug = dialogView.findViewById(R.id.btnCloseDebug);

            if (tvDebugLogs == null || btnClearLogs == null || btnRefreshLogs == null || btnCloseDebug == null) {
                Log.e("SentenceReader", "ERROR: One or more dialog views is null!");
                Toast.makeText(this, "Error: No se pudo cargar el diálogo de logs", Toast.LENGTH_LONG).show();
                return;
            }

            // Load initial logs
            String logs = DebugLogger.getAllLogs();
            Log.d("SentenceReader", "Logs loaded, length: " + logs.length());
            tvDebugLogs.setText(logs);

            btnRefreshLogs.setOnClickListener(v -> {
                Log.d("SentenceReader", "Refresh logs clicked");
                tvDebugLogs.setText(DebugLogger.getAllLogs());
                Toast.makeText(this, "Logs actualizados", Toast.LENGTH_SHORT).show();
            });

            btnClearLogs.setOnClickListener(v -> {
                Log.d("SentenceReader", "Clear logs clicked");
                DebugLogger.clearLogs();
                tvDebugLogs.setText(getString(R.string.debug_logs_cleared));
                Toast.makeText(this, getString(R.string.debug_logs_cleared), Toast.LENGTH_SHORT).show();
            });

            btnCloseDebug.setOnClickListener(v -> {
                Log.d("SentenceReader", "Close debug dialog clicked");
                dialog.dismiss();
            });

            Log.d("SentenceReader", "About to show dialog...");
            dialog.show();
            Log.d("SentenceReader", "Dialog shown successfully");

        } catch (Exception e) {
            Log.e("SentenceReader", "CRASH in showDebugLogsDialog: " + e.getMessage());
            Log.e("SentenceReader", "Stack trace: " + Log.getStackTraceString(e));
            Toast.makeText(this, "Error al abrir logs: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();

        if (ttsManager != null) {
            ttsManager.destroy();
        }
        if (bufferManager != null) {
            bufferManager.shutdown();
        }
        if (executor != null) {
            executor.shutdown();
        }
    }
}