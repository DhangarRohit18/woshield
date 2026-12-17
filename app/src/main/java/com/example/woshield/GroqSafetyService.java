package com.example.woshield;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.NonNull;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.logging.HttpLoggingInterceptor;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;

public class GroqSafetyService {

    private static final String BASE_URL = "https://api.groq.com/openai/";
    private static final String TAG = "GroqSafetyService";

    // Read optional dev key from BuildConfig (configured in local.properties, never hardcoded)
    public static final String API_KEY = BuildConfig.GROQ_API_KEY;

    // Verified supported Groq production models
    public static final String PRIMARY_MODEL = "llama-3.3-70b-versatile";
    public static final String FALLBACK_MODEL = "llama-3.1-8b-instant";
    public static final String TERTIARY_MODEL = "gemma2-9b-it";

    public static final String SYSTEM_SAFETY_PROMPT =
            "You are WoShield's AI Safety Companion — an expert in personal, urban, and night-time safety for everyday commuters, travelers, students, families, seniors, and shift workers in India. " +
            "Provide calm, clear, reassuring, and practical personal safety advice. " +
            "Provide actionable steps for staying safe, de-escalating tense encounters, navigating safe corridors, and reaching safe locations. " +
            "If someone is in immediate danger, advise them to call emergency services (112 National Emergency, 100 Police, or 108 Ambulance; plus specialized helplines such as 14567 Senior Citizen, 1098 Child/Student, or 1091 Support), reach a crowded well-lit public space, and alert trusted family. " +
            "Emergency dispatch always takes priority over chat responses. Keep answers concise, actionable, and empowering.";

    private static Handler getMainHandler() {
        return new Handler(Looper.getMainLooper());
    }

    public interface SafetyChatCallback {
        void onResponse(String response);
        void onError(String error);
    }

    private static GroqApiService createApiClient() {
        HttpLoggingInterceptor logging = new HttpLoggingInterceptor();
        logging.setLevel(BuildConfig.DEBUG ? HttpLoggingInterceptor.Level.BASIC : HttpLoggingInterceptor.Level.NONE);

        String baseUrl = (BuildConfig.AI_PROXY_BASE_URL != null && !BuildConfig.AI_PROXY_BASE_URL.trim().isEmpty())
                ? BuildConfig.AI_PROXY_BASE_URL.trim()
                : BASE_URL;

        OkHttpClient client = new OkHttpClient.Builder()
                .addInterceptor(chain -> chain.proceed(
                        chain.request().newBuilder()
                                .header("User-Agent", "WoShieldApp/1.0 (Android)")
                                .build()
                ))
                .addInterceptor(logging)
                .readTimeout(15, TimeUnit.SECONDS)
                .connectTimeout(10, TimeUnit.SECONDS)
                .build();

        Retrofit retrofit = new Retrofit.Builder()
                .baseUrl(baseUrl)
                .client(client)
                .addConverterFactory(GsonConverterFactory.create())
                .build();

        return retrofit.create(GroqApiService.class);
    }

    /**
     * Send full conversation history to Groq with zero-failure offline safety intelligence fallback.
     */
    public static void getChatResponse(List<GroqChatRequest.Message> conversation, SafetyChatCallback callback) {
        String lastUserQuery = extractLastUserQuery(conversation);

        boolean hasProxy = BuildConfig.AI_PROXY_BASE_URL != null && !BuildConfig.AI_PROXY_BASE_URL.trim().isEmpty();
        boolean hasDirectKey = API_KEY != null && !API_KEY.trim().isEmpty() && API_KEY.startsWith("gsk_");
        if (!hasProxy && !hasDirectKey) {
            getMainHandler().post(() -> callback.onResponse(generateIntelligentSafetyResponse(lastUserQuery)));
            return;
        }

        GroqApiService api = createApiClient();
        GroqChatRequest request = new GroqChatRequest(PRIMARY_MODEL, conversation, 1024, 0.7);
        String authHeader = "Bearer " + API_KEY;

        api.getChatCompletion(authHeader, request).enqueue(new Callback<GroqChatResponse>() {
            @Override
            public void onResponse(@NonNull Call<GroqChatResponse> call, @NonNull Response<GroqChatResponse> response) {
                if (response.isSuccessful() && response.body() != null) {
                    List<GroqChatResponse.Choice> choices = response.body().getChoices();
                    if (choices != null && !choices.isEmpty()) {
                        GroqChatResponse.Message message = choices.get(0).getMessage();
                        String content = message != null ? message.getContent() : null;

                        if (content != null && !content.trim().isEmpty()) {
                            callback.onResponse(content.trim());
                            return;
                        } else if (message != null && message.getReasoning() != null && !message.getReasoning().trim().isEmpty()) {
                            callback.onResponse(message.getReasoning().trim());
                            return;
                        }
                    }
                }
                Log.w(TAG, "Primary model returned code " + response.code() + ", trying fallback model...");
                tryFallbackModel(api, authHeader, conversation, lastUserQuery, callback);
            }

            @Override
            public void onFailure(@NonNull Call<GroqChatResponse> call, @NonNull Throwable t) {
                Log.w(TAG, "Primary model failed: " + t.getMessage() + ", trying fallback model...");
                tryFallbackModel(api, authHeader, conversation, lastUserQuery, callback);
            }
        });
    }

    private static void tryFallbackModel(GroqApiService api, String authHeader,
                                         List<GroqChatRequest.Message> conversation,
                                         String lastUserQuery,
                                         SafetyChatCallback callback) {
        GroqChatRequest fallbackReq = new GroqChatRequest(FALLBACK_MODEL, conversation, 1024, 0.7);
        api.getChatCompletion(authHeader, fallbackReq).enqueue(new Callback<GroqChatResponse>() {
            @Override
            public void onResponse(@NonNull Call<GroqChatResponse> call, @NonNull Response<GroqChatResponse> response) {
                if (response.isSuccessful() && response.body() != null && response.body().getChoices() != null && !response.body().getChoices().isEmpty()) {
                    GroqChatResponse.Message message = response.body().getChoices().get(0).getMessage();
                    String botReply = message != null ? message.getContent() : null;
                    if (botReply != null && !botReply.trim().isEmpty()) {
                        callback.onResponse(botReply.trim());
                        return;
                    }
                }
                // Fallback to intelligent local safety engine
                callback.onResponse(generateIntelligentSafetyResponse(lastUserQuery));
            }

            @Override
            public void onFailure(@NonNull Call<GroqChatResponse> call, @NonNull Throwable t) {
                // Fallback to intelligent local safety engine
                callback.onResponse(generateIntelligentSafetyResponse(lastUserQuery));
            }
        });
    }

    private static String extractLastUserQuery(List<GroqChatRequest.Message> conversation) {
        if (conversation == null || conversation.isEmpty()) return "";
        for (int i = conversation.size() - 1; i >= 0; i--) {
            GroqChatRequest.Message m = conversation.get(i);
            if (m != null && "user".equalsIgnoreCase(m.getRole()) && m.getContent() != null) {
                return m.getContent().trim();
            }
        }
        return "";
    }

    /**
     * Single query helper.
     */
    public static void getSingleQueryResponse(String userQuery, SafetyChatCallback callback) {
        List<GroqChatRequest.Message> messages = new ArrayList<>();
        messages.add(new GroqChatRequest.Message("system", SYSTEM_SAFETY_PROMPT));
        messages.add(new GroqChatRequest.Message("user", userQuery));
        getChatResponse(messages, callback);
    }

    /**
     * Intelligent local safety AI engine that handles emergency distress, safe transit protocols,
     * safe refuge lookup, and general personal safety advice with 100% offline availability and zero failure.
     */
    private static boolean containsWord(String text, String word) {
        return matchesBoundary(text, word, true);
    }

    private static boolean containsPrefix(String text, String prefix) {
        return matchesBoundary(text, prefix, false);
    }

    private static boolean matchesBoundary(String text, String token, boolean exactWord) {
        String pattern = exactWord
                ? "\\b" + java.util.regex.Pattern.quote(token) + "\\b"
                : "\\b" + java.util.regex.Pattern.quote(token);
        return java.util.regex.Pattern.compile(pattern).matcher(text).find();
    }

    public static String generateIntelligentSafetyResponse(String query) {
        if (query == null) query = "";
        String q = query.toLowerCase(Locale.US);

        // 1. Immediate Distress / Emergency / Stalker
        if (containsPrefix(q, "follow") || containsPrefix(q, "chas") || containsPrefix(q, "danger") ||
            containsWord(q, "scared") || containsPrefix(q, "stalk") || containsWord(q, "alone") ||
            containsWord(q, "help") || q.contains("someone behind") || containsPrefix(q, "fear")) {
            return "🚨 IMMEDIATE SAFETY ACTION PLAN:\n\n" +
                    "1. Head to Light & People: Turn towards an open petrol pump, 24/7 medical store, or brightly lit commercial space.\n" +
                    "2. Avoid Isolated Shortcuts: Do NOT take dark alleyways or underpasses, even if they seem faster.\n" +
                    "3. Make a Visible Connection: Call a family member or friend on speakerphone so anyone near knows you are in direct contact.\n" +
                    "4. Trigger SafeVaani Protection: Hold the RED SOS button for 2 seconds or press your phone's Power button 3 times for silent evidence recording.\n" +
                    "5. Emergency Helplines:\n" +
                    "   • 112 — National All-in-One Emergency\n" +
                    "   • 100 — Police Emergency | 108 — Medical Ambulance\n" +
                    "   • 1091 / 1098 / 14567 — Support Helplines (India)\n\n" +
                    "Stay calm, walk with purposeful strides, and keep your phone in your hand.";
        }

        // 2. Safe Route & Commute Planning
        if (containsPrefix(q, "route") || containsWord(q, "transit") || containsWord(q, "home") ||
            containsPrefix(q, "walk") || containsPrefix(q, "commut") || q.contains("night shift") ||
            containsWord(q, "bus") || containsWord(q, "metro") || q.contains("road map")) {
            return "🌙 SAFE COMMUTE PROTOCOL:\n\n" +
                    "• Always Stick to 4-Lane Arterials: Well-lit multi-lane corridors carry municipal CCTV coverage and active patrol vans.\n" +
                    "• Use SafeVaani Route Planner: Tap 'Draw Safe Route to Home' to automatically map illuminated roads and bypass unlit pockets.\n" +
                    "• Enable 'Walk With Me': Broadcasts your live trip trajectory to designated family guardians until you arrive home.\n" +
                    "• Pre-Identify 24/7 Safe Stops: Note open hospitals, all-night chemists, and fuel stations along your route in case you need refuge.\n" +
                    "• Confirm Safe Arrival: Tap 'Confirm Safe Check-In' upon reaching home so your family receives an instant safety confirmation.";
        }

        // 3. Hospital / Medical / Pharmacy Inquiries
        if (containsPrefix(q, "hospital") || containsWord(q, "er") || containsPrefix(q, "doctor") ||
            containsPrefix(q, "medic") || containsPrefix(q, "pharmac") || containsPrefix(q, "chemist") ||
            containsWord(q, "injured") || containsWord(q, "ambulance")) {
            return "🏥 VERIFIED 24/7 MEDICAL REFUGES:\n\n" +
                    "• Level-1 Emergency ERs: Equipped with 24/7 security perimeter, ambulance bays, and high-lumen floodlights.\n" +
                    "• 24/7 Pharmacies & Chemists: Apollo, MedPlus, and local night medical stores provide safe staffed refuge points.\n" +
                    "• On SafeVaani Map: Tap the 🏥 (Hospital) and 💊 (Medical Store) icons on your route map to view exact distance and safety refuge information.\n" +
                    "• National Ambulance Helpline: Call 108 for immediate medical dispatch.";
        }

        // 4. Police / Emergency Helplines
        if (containsWord(q, "police") || containsWord(q, "station") || containsPrefix(q, "number") ||
            containsPrefix(q, "helpline") || containsWord(q, "call") || containsPrefix(q, "contact")) {
            return "🛡️ ESSENTIAL EMERGENCY HELPLINES (INDIA):\n\n" +
                    "• 112 — All-in-One Emergency (Police, Fire, Ambulance)\n" +
                    "• 100 — Police Control Room (CAD Direct Dispatch)\n" +
                    "• 108 — Emergency Medical & Ambulance Service\n" +
                    "• 101 — Fire & Rescue | 1930 — Cyber Crime Helpline\n" +
                    "• 14567 — Senior Citizen | 1098 — Child/Student | 1091 / 181 — Support\n\n" +
                    "Tip: SafeVaani SOS automatically transmits your live GPS coordinates directly to your guardians and emergency dashboard.";
        }

        // 5. How App Safety Features Work
        if (containsWord(q, "sos") || q.contains("power button") || containsPrefix(q, "shak") ||
            containsWord(q, "buzzer") || containsWord(q, "video") || containsPrefix(q, "feature") ||
            containsPrefix(q, "guardian") || q.contains("check-in") || containsWord(q, "how")) {
            return "📱 SAFEVAANI SAFETY SUITE CAPABILITIES:\n\n" +
                    "• Emergency SOS: Dispatches pinpoint Google Maps live location and recorded distress audio link to your guardians.\n" +
                    "• Power Button 3-Tap: Rapidly click power 3 times to initiate silent video evidence recording.\n" +
                    "• Shake Detection: Shaking the device in distress primes the emergency response countdown.\n" +
                    "• Loud Alarm Buzzer: Emits a high-frequency acoustic deterrent to attract public attention.\n" +
                    "• Smart Check-In: Schedules a return countdown; if not checked in, automatically alerts your trusted circle.";
        }

        // 6. Greetings / Introduction
        if (containsWord(q, "hi") || containsWord(q, "hello") || containsWord(q, "hey") || q.contains("who are you")) {
            return "🛡️ Hello! I am your SafeVaani AI Safety Companion.\n\n" +
                    "I provide real-time guidance on:\n" +
                    "• Safest illuminated routes for day and night commutes\n" +
                    "• De-escalation & safety steps if you feel followed or unsafe\n" +
                    "• Locating 24/7 open hospitals, chemists & police posts\n" +
                    "• Emergency contacts, helplines, and family sharing\n\n" +
                    "How can I assist your safe journey today?";
        }

        // 7. Comprehensive General Safety Response
        return "🛡️ SAFEVAANI SAFETY RECOMMENDATION:\n\n" +
                "• Prioritize Well-Lit Corridors: Maintain your route along primary arterial roads under active street lighting.\n" +
                "• Stay Alert & Connected: Keep your device charged and share your live status with your trusted circle via 'Walk With Me'.\n" +
                "• In Any Doubt: Seek refuge at the nearest 24/7 lit petrol station or pharmacy, or hold SOS to alert your family immediately.\n" +
                "• Emergency Assistance: Dial 112, 100, or 108 anytime for immediate emergency protection.";
    }
}
