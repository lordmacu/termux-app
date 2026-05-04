package com.termux.app.ai;

import android.app.DownloadManager;
import android.content.Context;
import android.net.Uri;

import java.io.File;
import java.util.concurrent.Executors;

/**
 * Manages download and on-device inference of a small Gemma model via MediaPipe LLM Inference.
 *
 * MediaPipe 0.10.24 API:
 *   - Temperature / TopK settings removed from options; use model defaults.
 *   - generateResponseAsync(prompt, ProgressListener) returns a ListenableFuture and streams
 *     tokens through the listener with (partialText, isDone).
 *
 * Model: Gemma 3 1B instruction-tuned, INT4 (~529 MB) from litert-community.
 */
public class LocalLlmHelper {

    public static final String MODEL_URL =
        "https://huggingface.co/litert-community/Gemma3-1B-IT/resolve/main/gemma3-1b-it-int4.task";
    public static final String MODEL_FILENAME = "gemma3-1b-it-int4.task";
    private static final long MODEL_MIN_BYTES = 400_000_000L;

    public interface TextCallback {
        void call(String text);
    }

    private final Context mContext;
    private final StringBuilder mAccumulated = new StringBuilder();

    /** The MediaPipe inference instance (Object to avoid class-loading on unsupported devices). */
    private Object mInference;

    public LocalLlmHelper(Context context) {
        mContext = context.getApplicationContext();
    }

    public File getModelFile() {
        File dir = mContext.getExternalFilesDir("models");
        if (dir == null) dir = new File(mContext.getFilesDir(), "models");
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
        return new File(dir, MODEL_FILENAME);
    }

    public boolean isModelDownloaded() {
        File f = getModelFile();
        return f.exists() && f.length() >= MODEL_MIN_BYTES;
    }

    /**
     * Enqueue the model download.
     * @param dm    Android DownloadManager
     * @param token HuggingFace access token (may be null/empty for public repos)
     */
    public long startDownload(DownloadManager dm, String token) {
        DownloadManager.Request req = new DownloadManager.Request(Uri.parse(MODEL_URL))
            .setTitle("Descargando modelo Gemma…")
            .setDescription("Optimizador de texto local · ~529 MB")
            .setDestinationUri(Uri.fromFile(getModelFile()))
            .setNotificationVisibility(
                DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
        if (token != null && !token.isEmpty()) {
            req.addRequestHeader("Authorization", "Bearer " + token);
        }
        return dm.enqueue(req);
    }

    /**
     * Initializes the MediaPipe LLM engine.
     * BLOCKING — run on a background thread.
     */
    public void initialize() throws Exception {
        if (mInference != null) return;

        com.google.mediapipe.tasks.genai.llminference.LlmInference.LlmInferenceOptions opts =
            com.google.mediapipe.tasks.genai.llminference.LlmInference.LlmInferenceOptions
                .builder()
                .setModelPath(getModelFile().getAbsolutePath())
                .setMaxTokens(512)
                .setMaxTopK(40)
                .build();

        mInference = com.google.mediapipe.tasks.genai.llminference.LlmInference
            .createFromOptions(mContext, opts);
    }

    public boolean isReady() {
        return mInference != null;
    }

    /**
     * Optimize and translate the given text using the local model.
     * Streaming tokens arrive via onToken; onDone fires on completion; onError on failure.
     */
    public void optimizeAsync(String input, TextCallback onToken, TextCallback onDone,
                              TextCallback onError) {
        if (mInference == null) { onError.call("Modelo no inicializado"); return; }

        mAccumulated.setLength(0);

        String prompt =
            "<start_of_turn>user\n" +
            "Improve the following text and translate it to English. " +
            "Return ONLY the improved English text — no explanation, no intro.\n\n" +
            "Text: " + input + "\n<end_of_turn>\n<start_of_turn>model\n";

        try {
            com.google.common.util.concurrent.ListenableFuture<String> future =
                ((com.google.mediapipe.tasks.genai.llminference.LlmInference) mInference)
                    .generateResponseAsync(prompt, (partialResult, isDone) -> {
                        mAccumulated.append(partialResult);
                        onToken.call(mAccumulated.toString());
                        if (isDone) {
                            onDone.call(mAccumulated.toString().trim());
                        }
                    });

            com.google.common.util.concurrent.Futures.addCallback(future,
                new com.google.common.util.concurrent.FutureCallback<String>() {
                    @Override public void onSuccess(String result) { /* handled in listener */ }
                    @Override public void onFailure(Throwable t) {
                        onError.call(t.getMessage() != null
                            ? t.getMessage() : "Error desconocido");
                    }
                },
                Executors.newSingleThreadExecutor());

        } catch (Exception e) {
            onError.call(e.getMessage() != null ? e.getMessage() : "Error al ejecutar el modelo");
        }
    }

    public void close() {
        if (mInference instanceof
            com.google.mediapipe.tasks.genai.llminference.LlmInference) {
            ((com.google.mediapipe.tasks.genai.llminference.LlmInference) mInference).close();
            mInference = null;
        }
    }
}
