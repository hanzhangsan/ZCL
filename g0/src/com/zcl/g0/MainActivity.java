package com.zcl.g0;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.zcl.client.NativeBridge;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public final class MainActivity extends Activity {
    private TextView status;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(64, 96, 64, 64);
        root.setBackgroundColor(Color.rgb(49, 50, 51));

        TextView title = new TextView(this);
        title.setText("ZCL G0");
        title.setTextColor(Color.rgb(108, 195, 73));
        title.setTextSize(40);
        root.addView(title, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView subtitle = new TextView(this);
        subtitle.setText("OpenJDK 25 / JNI smoke test\nTarget: Snapdragon 8 Gen 3 / Android 15");
        subtitle.setTextColor(Color.rgb(208, 209, 212));
        subtitle.setTextSize(14);
        root.addView(subtitle, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        Button run = new Button(this);
        run.setText("Run JVM smoke test");
        run.setAllCaps(false);
        root.addView(run, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        status = new TextView(this);
        status.setText("G0: not run");
        status.setTextColor(Color.rgb(208, 209, 212));
        status.setTextSize(13);
        status.setGravity(Gravity.START);
        root.addView(status, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        setContentView(root);

        run.setOnClickListener(v -> {
            run.setEnabled(false);
            status.setTextColor(Color.rgb(208, 209, 212));
            status.setText("Creating JVM... first run extracts the bundled JRE");
            new Thread(() -> {
                String result = "FAIL: unknown";
                try {
                    File jreHome = ensureJre();
                    File smokeJar = copyAsset("smoke.jar", new File(getFilesDir(), "smoke.jar"));
                    File lwjglJar = copyAsset("lwjgl.jar", new File(getFilesDir(), "lwjgl.jar"));
                    result = NativeBridge.runJvmSmokeTest(
                            jreHome.getAbsolutePath(),
                            smokeJar.getAbsolutePath() + ":" + lwjglJar.getAbsolutePath(),
                            getApplicationInfo().nativeLibraryDir,
                            getCacheDir().getAbsolutePath());
                } catch (Throwable t) {
                    result = "FAIL: " + t.getClass().getSimpleName() + ": " + t.getMessage();
                }
                final String shown = result;
                runOnUiThread(() -> {
                    status.setTextColor(shown.startsWith("FAIL")
                            ? Color.rgb(244, 109, 109) : Color.rgb(108, 195, 73));
                    status.setText(shown);
                    run.setEnabled(true);
                });
            }, "zcl-g0").start();
        });
    }

    private File ensureJre() throws Exception {
        File dst = new File(getFilesDir(), "jre25");
        File marker = new File(dst, "lib/modules");
        if (marker.exists()) return dst;
        if (!dst.mkdirs() && !dst.isDirectory()) throw new IllegalStateException("mkdirs failed");

        try (InputStream input = getAssets().open("jre25.zip");
             ZipInputStream zip = new ZipInputStream(input)) {
            ZipEntry entry;
            byte[] buffer = new byte[1024 * 64];
            while ((entry = zip.getNextEntry()) != null) {
                String name = entry.getName().replace('\\', '/');
                File out = new File(dst, name);
                if (entry.isDirectory()) {
                    out.mkdirs();
                } else {
                    File parent = out.getParentFile();
                    if (parent != null && !parent.exists() && !parent.mkdirs()) {
                        throw new IllegalStateException("mkdirs failed: " + parent);
                    }
                    try (FileOutputStream fos = new FileOutputStream(out)) {
                        int n;
                        while ((n = zip.read(buffer)) > 0) fos.write(buffer, 0, n);
                    }
                }
                zip.closeEntry();
            }
        }
        if (!marker.exists()) throw new IllegalStateException("jre25.zip missing lib/modules");
        return dst;
    }

    private File copyAsset(String name, File dst) throws Exception {
        if (dst.exists() && dst.length() > 0) return dst;
        File parent = dst.getParentFile();
        if (parent != null) parent.mkdirs();
        try (InputStream input = getAssets().open(name);
             FileOutputStream output = new FileOutputStream(dst)) {
            byte[] buffer = new byte[1024 * 64];
            int n;
            while ((n = input.read(buffer)) > 0) output.write(buffer, 0, n);
        }
        return dst;
    }
}
