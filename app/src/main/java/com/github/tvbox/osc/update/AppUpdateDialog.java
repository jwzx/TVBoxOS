package com.github.tvbox.osc.update;

import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.DialogInterface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.Window;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.FragmentManager;

import com.github.tvbox.osc.BuildConfig;
import com.github.tvbox.osc.R;
import com.github.tvbox.osc.parental.ParentalLock;
import com.github.tvbox.osc.ui.dialog.BaseDialog;

import java.io.File;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

public final class AppUpdateDialog extends DialogFragment {
    private static final String TAG = "app_update_dialog";
    private static final Executor DOWNLOADS = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private ApkUpdate download;
    private File verifiedApk;
    private Button later;
    private Button action;
    private ProgressBar progress;
    private TextView status;

    static boolean show(FragmentManager manager, String tag, String notes, String url) {
        if (manager.isStateSaved()) return false;
        if (manager.findFragmentByTag(TAG) != null) return true;
        Bundle args = new Bundle();
        args.putString("tag", tag);
        args.putString("notes", notes);
        args.putString("url", url);
        AppUpdateDialog fragment = new AppUpdateDialog();
        fragment.setArguments(args);
        fragment.showNow(manager, TAG);
        return true;
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(Bundle savedInstanceState) {
        BaseDialog dialog = new BaseDialog(requireActivity(), R.style.CustomDialogStyleDim);
        dialog.setContentView(R.layout.dialog_app_update);
        dialog.setCanceledOnTouchOutside(false);
        Bundle args = requireArguments();
        TextView title = dialog.findViewById(R.id.app_update_title);
        title.setText(getString(R.string.app_update_available, args.getString("tag")));
        String notes = args.getString("notes", "");
        if (!notes.isEmpty()) {
            ((TextView) dialog.findViewById(R.id.app_update_notes)).setText(notes);
        }

        later = dialog.findViewById(R.id.app_update_later);
        later.setOnClickListener(view -> dismiss());
        action = dialog.findViewById(R.id.app_update_download);
        action.setOnClickListener(view -> {
            if (verifiedApk == null) startDownload();
            else openInstaller();
        });
        progress = dialog.findViewById(R.id.app_update_progress);
        status = dialog.findViewById(R.id.app_update_status);
        return dialog;
    }

    @Override
    public void onStart() {
        super.onStart();
        if (!ReleaseVersion.isNewer(requireArguments().getString("tag"), BuildConfig.VERSION_NAME)) {
            dismissAllowingStateLoss();
            return;
        }
        if (download == null && verifiedApk == null) later.requestFocus();
    }

    private void startDownload() {
        if (download != null || !ParentalLock.get(requireContext()).canPlay()) return;
        ApkUpdate task = new ApkUpdate();
        download = task;
        action.setEnabled(false);
        later.setText(R.string.app_update_cancel_download);
        later.requestFocus();
        showProgress(ApkUpdate.Progress.UNKNOWN);
        Context context = requireContext().getApplicationContext();
        String tag = requireArguments().getString("tag");
        String url = requireArguments().getString("url");
        DOWNLOADS.execute(() -> {
            try {
                File apk = task.download(context, tag, url, percent -> MAIN.post(() -> {
                    if (download == task) showProgress(percent);
                }));
                MAIN.post(() -> finishDownload(task, apk, R.string.app_update_ready));
            } catch (ApkUpdate.InvalidApkException invalid) {
                MAIN.post(() -> finishDownload(task, null, R.string.app_update_invalid_apk));
            } catch (Exception failure) {
                MAIN.post(() -> finishDownload(task, null, R.string.app_update_download_failed));
            }
        });
    }

    private void showProgress(int percent) {
        progress.setVisibility(View.VISIBLE);
        progress.setIndeterminate(percent < 0);
        if (percent >= 0) {
            progress.setProgress(percent);
            showStatus(getString(R.string.app_update_download_percent, percent));
        } else {
            int message = percent == ApkUpdate.Progress.VERIFYING
                    ? R.string.app_update_verifying : R.string.app_update_downloading;
            showStatus(getString(message));
        }
    }

    private void finishDownload(ApkUpdate task, File apk, int message) {
        if (download != task) return;
        download = null;
        verifiedApk = apk;
        progress.setVisibility(View.GONE);
        showStatus(getString(message));
        later.setText(R.string.app_update_later);
        action.setText(apk == null ? R.string.app_update_retry : R.string.app_update_install);
        action.setEnabled(true);
        action.requestFocus();
        if (apk != null) openInstaller();
    }

    private void showStatus(String text) {
        status.setVisibility(View.VISIBLE);
        status.setText(text);
    }

    private void openInstaller() {
        Dialog dialog = getDialog();
        Window window = dialog == null ? null : dialog.getWindow();
        if (!isResumed() || window == null || !window.getDecorView().hasWindowFocus()
                || !ParentalLock.get(requireContext()).canPlay()) return;
        if (!verifiedApk.isFile()) {
            verifiedApk = null;
            action.setText(R.string.app_update_retry);
            showStatus(getString(R.string.app_update_download_failed));
            return;
        }
        try {
            startActivity(ApkUpdate.installerIntent(requireContext(), verifiedApk, true));
        } catch (ActivityNotFoundException | IllegalArgumentException | SecurityException failure) {
            showStatus(getString(R.string.app_update_installer_unavailable));
        }
    }

    @Override
    public void onDismiss(@NonNull DialogInterface dialog) {
        cancelDownload();
        super.onDismiss(dialog);
    }

    @Override
    public void onDestroyView() {
        cancelDownload();
        verifiedApk = null;
        super.onDestroyView();
    }

    private void cancelDownload() {
        if (download != null) {
            download.cancel();
            download = null;
        }
    }
}
