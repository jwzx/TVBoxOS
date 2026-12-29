package com.github.tvbox.osc.update;

import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.view.Window;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.FragmentManager;

import com.github.tvbox.osc.BuildConfig;
import com.github.tvbox.osc.R;
import com.github.tvbox.osc.parental.ParentalLock;
import com.github.tvbox.osc.ui.dialog.BaseDialog;
import com.github.tvbox.osc.ui.tv.QRCodeGen;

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
    private Button manual;
    private View notesPanel;
    private View manualPanel;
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
        notesPanel = dialog.findViewById(R.id.app_update_notes_panel);
        manualPanel = dialog.findViewById(R.id.app_update_manual_panel);
        manual = dialog.findViewById(R.id.app_update_manual);
        manual.setOnClickListener(view -> {
            if (ParentalLock.get(requireContext()).canPlay()) {
                showManual(manualPanel.getVisibility() != View.VISIBLE);
            }
        });
        dialog.findViewById(R.id.app_update_open_page).setOnClickListener(view -> {
            if (!ParentalLock.get(requireContext()).canPlay()) return;
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(ReleaseVersion.RELEASES)));
            } catch (ActivityNotFoundException | SecurityException unavailable) {
                Toast.makeText(requireContext(), R.string.app_update_no_browser, Toast.LENGTH_LONG).show();
            }
        });
        action = dialog.findViewById(R.id.app_update_download);
        action.setOnClickListener(view -> {
            if (verifiedApk == null) startDownload();
            else openInstaller();
        });
        progress = dialog.findViewById(R.id.app_update_progress);
        status = dialog.findViewById(R.id.app_update_status);
        return dialog;
    }

    private void showManual(boolean visible) {
        if (visible) {
            ImageView qr = manualPanel.findViewById(R.id.app_update_qr);
            if (qr.getDrawable() == null) {
                qr.setImageBitmap(QRCodeGen.generateBitmap(ReleaseVersion.RELEASES, 384, 384, 4));
            }
        }
        notesPanel.setVisibility(visible ? View.GONE : View.VISIBLE);
        manualPanel.setVisibility(visible ? View.VISIBLE : View.GONE);
        manual.setText(visible ? R.string.app_update_notes_button : R.string.app_update_manual);
        if (visible) manualPanel.findViewById(R.id.app_update_open_page).requestFocus();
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
        showManual(false);
        manual.setVisibility(View.GONE);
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
                Log.w(ApkUpdate.LOG_TAG, "rejected=" + invalid.reason.name());
                MAIN.post(() -> finishDownload(task, null, errorMessage(invalid.reason)));
            } catch (Exception failure) {
                MAIN.post(() -> {
                    if (download != task) return;
                    Log.w(ApkUpdate.LOG_TAG, "download=" + failure.getClass().getSimpleName());
                    finishDownload(task, null, R.string.app_update_download_failed);
                });
            }
        });
    }

    private static int errorMessage(ApkVerifier.Result reason) {
        switch (reason) {
            case INVALID_CONTENT: return R.string.app_update_invalid_apk;
            case INCOMPLETE: return R.string.app_update_incomplete;
            case PARSE_FAILED: return R.string.app_update_parse_failed;
            case WRONG_PACKAGE: return R.string.app_update_wrong_package;
            case WRONG_VERSION: return R.string.app_update_wrong_version;
            case INSTALLED_UNREADABLE: return R.string.app_update_installed_unreadable;
            case APK_SIGNATURE_UNREADABLE: return R.string.app_update_signature_unreadable;
            case SIGNATURE_MISMATCH: return R.string.app_update_signature_mismatch;
            default: return R.string.app_update_download_failed;
        }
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
        manual.setVisibility(View.VISIBLE);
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
            Log.w(ApkUpdate.LOG_TAG, "installer=" + failure.getClass().getSimpleName());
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
