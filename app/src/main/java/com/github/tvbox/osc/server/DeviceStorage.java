package com.github.tvbox.osc.server;

import android.content.Context;
import android.util.AtomicFile;
import android.util.Log;

import androidx.core.content.ContextCompat;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** 独立于 Hawk、用户导出和系统备份。存储异常时继续支持原有临时配对。 */
public final class DeviceStorage implements DeviceTrust.Storage {
    private final AtomicFile file;

    private DeviceStorage(File directory) {
        file = new AtomicFile(new File(directory, "remote-devices.json"));
    }

    public static void init(Context app) {
        try {
            File directory = ContextCompat.getNoBackupFilesDir(app);
            if (directory == null) return;
            RemotePairing.init(new DeviceTrust(new DeviceStorage(directory)));
        } catch (IOException | RuntimeException | LinkageError unavailable) {
            Log.w("TvDiscovery", "无法读取设备授权，使用临时配对");
        }
    }

    @Override public String read() throws IOException {
        try {
            return new String(file.readFully(), StandardCharsets.UTF_8);
        } catch (FileNotFoundException empty) {
            if (file.getBaseFile().exists()) throw empty;
            return null;
        }
    }

    @Override public void write(String data) throws IOException {
        FileOutputStream stream = file.startWrite();
        try {
            stream.write(data.getBytes(StandardCharsets.UTF_8));
            stream.getFD().sync();
            file.finishWrite(stream);
        } catch (IOException | RuntimeException failure) {
            file.failWrite(stream);
            throw failure;
        }
    }
}
