package com.example.woshield;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.telephony.SmsManager;
import android.util.Log;

import com.example.woshield.core.AppExecutors;
import com.example.woshield.data.local.PendingEmergencyEventEntity;
import com.example.woshield.data.local.WoShieldDatabase;

/**
 * Tracks carrier dispatch (SENT) vs recipient delivery (DELIVERED) results and persists them
 * cleanly into the durable Room emergency outbox without triggering background UI churn.
 */
public class SmsStatusReceiver extends BroadcastReceiver {

    public static final String ACTION_SMS_SENT = "com.example.woshield.ACTION_SMS_SENT";
    public static final String ACTION_SMS_DELIVERED = "com.example.woshield.ACTION_SMS_DELIVERED";
    public static final String EXTRA_RECIPIENT = "recipient";
    public static final String EXTRA_PART_INDEX = "part_index";
    public static final String EXTRA_TOTAL_PARTS = "total_parts";
    public static final String EXTRA_ALERT_ID = "alert_id";

    private static final String TAG = "SmsStatusReceiver";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || intent.getAction() == null) {
            return;
        }
        String action = intent.getAction();
        String recipient = intent.getStringExtra(EXTRA_RECIPIENT);
        String targetLabel = (recipient == null || recipient.isEmpty()) ? "contact" : maskRecipient(recipient);
        String alertId = intent.getStringExtra(EXTRA_ALERT_ID);
        int partIndex = intent.getIntExtra(EXTRA_PART_INDEX, 0);
        int totalParts = intent.getIntExtra(EXTRA_TOTAL_PARTS, 1);

        if (ACTION_SMS_SENT.equals(action)) {
            handleSentResult(context, alertId, getResultCode(), intent.getIntExtra("errorCode", -1), targetLabel, partIndex, totalParts);
        } else if (ACTION_SMS_DELIVERED.equals(action)) {
            if (getResultCode() == Activity.RESULT_OK) {
                Log.d(TAG, "Emergency SMS delivered to " + targetLabel + " (part " + (partIndex + 1) + "/" + totalParts + ")");
                persistSmsStatus(context, alertId, PendingEmergencyEventEntity.SMS_DELIVERED);
            } else {
                Log.w(TAG, "Emergency SMS delivery status=" + getResultCode() + " for " + targetLabel);
            }
        }
    }

    private void handleSentResult(
            Context context,
            String alertId,
            int resultCode,
            int errorCode,
            String targetLabel,
            int partIndex,
            int totalParts) {
        if (resultCode == Activity.RESULT_OK) {
            Log.d(TAG, "Emergency SMS sent to " + targetLabel + " (part " + (partIndex + 1) + "/" + totalParts + ")");
            persistSmsStatus(context, alertId, PendingEmergencyEventEntity.SMS_SENT);
            return;
        }

        String reason;
        switch (resultCode) {
            case SmsManager.RESULT_ERROR_NO_SERVICE:
                reason = "No cellular service";
                break;
            case SmsManager.RESULT_ERROR_RADIO_OFF:
                reason = "Cellular radio off";
                break;
            case SmsManager.RESULT_ERROR_NULL_PDU:
                reason = "Invalid SMS PDU";
                break;
            case SmsManager.RESULT_ERROR_GENERIC_FAILURE:
            default:
                reason = "Carrier error" + (errorCode != -1 ? " (" + errorCode + ")" : "");
                break;
        }

        Log.e(TAG, "Emergency SMS failed for " + targetLabel + ": " + reason + " [code=" + resultCode + "]");
        persistSmsStatus(context, alertId, PendingEmergencyEventEntity.SMS_FAILED);
    }

    private void persistSmsStatus(Context context, String alertId, String status) {
        if (context == null || alertId == null || alertId.isEmpty()) {
            return;
        }
        final Context appContext = context.getApplicationContext();
        final PendingResult pendingResult = goAsync();
        AppExecutors.getInstance().diskIO().execute(() -> {
            try {
                PendingEmergencyEventEntity current = WoShieldDatabase.getInstance(appContext)
                        .pendingEmergencyDao()
                        .findById(alertId);
                if (current != null && PendingEmergencyEventEntity.SMS_DELIVERED.equals(current.smsDeliveryStatus)) {
                    return;
                }
                WoShieldDatabase.getInstance(appContext)
                        .pendingEmergencyDao()
                        .updateSmsStatus(alertId, status, System.currentTimeMillis());
            } catch (Exception e) {
                Log.w(TAG, "Unable to persist SMS status", e);
            } finally {
                if (pendingResult != null) {
                    pendingResult.finish();
                }
            }
        });
    }

    private static String maskRecipient(String recipient) {
        if (recipient == null || recipient.length() <= 4) {
            return "***";
        }
        return "***" + recipient.substring(recipient.length() - 4);
    }
}
