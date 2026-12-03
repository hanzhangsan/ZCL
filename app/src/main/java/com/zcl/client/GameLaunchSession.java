package com.zcl.client;

import android.util.AtomicFile;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** Durable launch outcome shared by the launcher and its game process. */
final class GameLaunchSession {
    static final String EXTRA = "zclLaunchSession";
    private final AtomicFile file;
    private final String id;

    GameLaunchSession(File instance, String id) {
        this.file = new AtomicFile(new File(instance, "zcl-launch-session.json"));
        this.id = id;
    }

    void prepare() throws IOException {
        write("prepared", "", false);
    }

    synchronized void record(String stage, String detail) throws IOException {
        JSONObject previous = read();
        if (!id.equals(previous.optString("id"))) return;
        write(stage, detail, "ready".equals(stage) || previous.optBoolean("ready"));
    }

    synchronized JSONObject read() throws IOException {
        try {
            return new JSONObject(new String(file.readFully(), StandardCharsets.UTF_8));
        } catch (JSONException error) {
            throw new IOException("Invalid launch session", error);
        }
    }

    private void write(String stage, String detail, boolean ready) throws IOException {
        byte[] bytes;
        try {
            bytes = new JSONObject().put("id", id).put("stage", stage)
                    .put("detail", detail).put("ready", ready)
                    .toString().getBytes(StandardCharsets.UTF_8);
        } catch (JSONException error) {
            throw new IOException(error);
        }
        FileOutputStream output = file.startWrite();
        try {
            output.write(bytes);
            file.finishWrite(output);
        } catch (IOException error) {
            file.failWrite(output);
            throw error;
        }
    }
}
