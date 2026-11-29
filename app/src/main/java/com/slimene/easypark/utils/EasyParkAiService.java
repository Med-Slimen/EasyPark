package com.slimene.easypark.utils;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.slimene.easypark.model.AppConfig;
import com.slimene.easypark.model.ParkingSpot;
import com.slimene.easypark.model.User;
import com.slimene.easypark.repository.SessionRepository;
import com.slimene.easypark.repository.Tariff;
import com.slimene.easypark.repository.TariffRepository;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class EasyParkAiService {

    // Logcat tag for debugging
    private static final String TAG = "EasyParkAI";

    // AI Model Constant
    private static final String MODEL = "gemini-3.5-flash-lite";

    // Static description of EasyPark app features and rules
    private static final String APP_KNOWLEDGE =
            "EasyPark is a smart parking management application in Tunisia.\n" +
            "Roles:\n" +
            "- Client: Can view free parking spots in real time, reserve a spot, monitor active sessions, top up digital wallet balance, register vehicles, and view ticket history.\n" +
            "- Agent: On-site parking staff. Can view parking occupancy grid, confirm client arrivals, cancel reservations, process exit settlements (cash or wallet), and view ticket receipts.\n" +
            "- Admin: Full control. Can add, edit, or delete parking spots, manage tariffs (hourly rates for cars and motos), manage user accounts (suspend, reactivate, or delete), and view financial reports. Super-admin (admin@easypark.tn) can manage other admin accounts.\n" +
            "\n" +
            "Rules & Operating Logic:\n" +
            "- Spot Reservation: A client can reserve an available spot. They have 15 minutes to arrive and park. If 15 minutes expire without arrival, the reservation is cancelled and spot returns to free.\n" +
            "- Minimum Parking Time: Minimum parking duration is 3 minutes.\n" +
            "- Billing Calculation: Parking fees are calculated per hour, rounded UP to the next full hour (e.g. 1 to 60 minutes = 1 hour billed, 61 to 120 minutes = 2 hours billed).\n" +
            "- Currency & Tariffs: Rates and balances are in Tunisian Dinars (DT), calculated in millimes (1 DT = 1000 millimes).\n" +
            "- Digital Wallet: Clients can top up their wallet balance using credit card in the Wallet section.\n" +
            "- Payment & Exit: Parking sessions can be paid automatically from client wallet balance or settled in cash with an agent at exit.";

    public interface AiCallback {
        void onResponse(String responseText);
        void onError(Exception e);
    }

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final FirebaseFirestore db = FirebaseFirestore.getInstance();

    // Helper exception class to signal retryable HTTP/network errors
    private static class RetryableApiException extends Exception {
        private final int statusCode;

        RetryableApiException(int statusCode, String message) {
            super(message);
            this.statusCode = statusCode;
        }

        public int getStatusCode() {
            return statusCode;
        }
    }

    // Public method to send a prompt to the AI Assistant
    public void askAssistant(Context context, String userQuery, AiCallback callback) {
        if (userQuery == null || userQuery.trim().isEmpty()) {
            mainHandler.post(() -> callback.onError(new Exception("Veuillez poser une question.")));
            return;
        }

        final String query = userQuery.trim();

        // Retrieve live user profile and current tariff rates
        User profile = SessionRepository.getInstance().getCurrentProfile();
        Tariff tariff = TariffRepository.getInstance().getCurrentTariff();

        // Fetch live parking spot stats from Firestore
        db.collection("spots")
                .get()
                .addOnSuccessListener(queryDocumentSnapshots -> {
                    int freeCars = 0, freeMotos = 0;
                    String activeSpotInfo = "Aucune réservation active";

                    String uid = FirebaseAuth.getInstance().getCurrentUser() != null ?
                            FirebaseAuth.getInstance().getCurrentUser().getUid() : "";

                    for (DocumentSnapshot doc : queryDocumentSnapshots.getDocuments()) {
                        ParkingSpot spot = doc.toObject(ParkingSpot.class);
                        if (spot != null) {
                            String status = spot.getStatus() != null ? spot.getStatus() : "";
                            String type = spot.getType() != null ? spot.getType() : "voiture";

                            if ("libre".equalsIgnoreCase(status)) {
                                if ("moto".equalsIgnoreCase(type)) freeMotos++; else freeCars++;
                            }

                            if (!uid.isEmpty() && uid.equals(spot.getClientId()) && !"libre".equalsIgnoreCase(status)) {
                                activeSpotInfo = "Place " + spot.getSpotId() + " (" + status + ")";
                            }
                        }
                    }

                    final int finalFreeCars = freeCars;
                    final int finalFreeMotos = freeMotos;
                    final String finalActiveSpot = activeSpotInfo;

                    // Execute API call on background thread
                    executor.execute(() -> {
                        try {
                            String response = executeApiCallWithRetry(query, profile, tariff, finalFreeCars, finalFreeMotos, finalActiveSpot);
                            mainHandler.post(() -> callback.onResponse(response));
                        } catch (Exception e) {
                            mainHandler.post(() -> callback.onError(e));
                        }
                    });
                })
                .addOnFailureListener(e -> {
                    // Execute API call even if spot query failed
                    executor.execute(() -> {
                        try {
                            String response = executeApiCallWithRetry(query, profile, tariff, 0, 0, "Non disponible");
                            mainHandler.post(() -> callback.onResponse(response));
                        } catch (Exception ex) {
                            mainHandler.post(() -> callback.onError(ex));
                        }
                    });
                });
    }

    // Execute API call with a single retry on network/timeout/429/500/503 errors
    private String executeApiCallWithRetry(String userQuery, User profile, Tariff tariff, int freeCars, int freeMotos, String activeSpot) throws Exception {
        try {
            return executeSingleApiCall(userQuery, profile, tariff, freeCars, freeMotos, activeSpot);
        } catch (RetryableApiException e) {
            Log.w(TAG, "Retryable API error (" + e.getMessage() + "). Retrying ONCE after 1 second...");
            try {
                Thread.sleep(1000);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            // Retry once
            return executeSingleApiCall(userQuery, profile, tariff, freeCars, freeMotos, activeSpot);
        }
    }

    // Make single HTTP POST request to Google Gemini API
    private String executeSingleApiCall(String userQuery, User profile, Tariff tariff, int freeCars, int freeMotos, String activeSpot) throws Exception {
        String apiKey = AppConfig.GEMINI_API_KEY;
        if (apiKey == null || apiKey.trim().isEmpty() || "YOUR_GEMINI_API_KEY".equals(apiKey)) {
            Log.e(TAG, "Gemini API Key is missing or invalid in AppConfig / local.properties.");
            throw new Exception("Le service IA est mal configuré.");
        }

        HttpURLConnection conn = null;
        try {
            // Build Gemini endpoint URL
            String endpoint = "https://generativelanguage.googleapis.com/v1beta/models/" + MODEL + ":generateContent";
            URL url = new URL(endpoint);

            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type", "application/json");
            // Pass API key in header "x-goog-api-key"
            conn.setRequestProperty("x-goog-api-key", apiKey.trim());
            // 20-second connect & read timeouts
            conn.setConnectTimeout(20000);
            conn.setReadTimeout(20000);
            conn.setDoOutput(true);

            // Construct JSON request body
            String requestPayload = buildJsonRequestBody(userQuery, profile, tariff, freeCars, freeMotos, activeSpot);

            // Write payload to HTTP stream
            OutputStream os = conn.getOutputStream();
            os.write(requestPayload.getBytes(StandardCharsets.UTF_8));
            os.flush();
            os.close();

            int code = conn.getResponseCode();

            if (code == 200) {
                // Read success response
                BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8));
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = br.readLine()) != null) {
                    sb.append(line);
                }
                br.close();

                // Parse JSON response
                JSONObject responseJson = new JSONObject(sb.toString());
                JSONArray candidates = responseJson.optJSONArray("candidates");
                if (candidates != null && candidates.length() > 0) {
                    JSONObject candidate = candidates.getJSONObject(0);
                    JSONObject content = candidate.optJSONObject("content");
                    if (content != null) {
                        JSONArray parts = content.optJSONArray("parts");
                        if (parts != null && parts.length() > 0) {
                            String text = parts.getJSONObject(0).optString("text");
                            if (text != null && !text.trim().isEmpty()) {
                                return text.trim();
                            }
                        }
                    }
                }
                // Text missing or blocked by safety filter
                Log.e(TAG, "Gemini API returned HTTP 200 but text was missing or blocked.");
                throw new Exception("Le service IA est indisponible, réessayer plus tard.");
            } else {
                // Read error body from error stream
                String errorBody = "";
                if (conn.getErrorStream() != null) {
                    BufferedReader br = new BufferedReader(new InputStreamReader(conn.getErrorStream(), StandardCharsets.UTF_8));
                    StringBuilder sb = new StringBuilder();
                    String line;
                    while ((line = br.readLine()) != null) {
                        sb.append(line);
                    }
                    br.close();
                    errorBody = sb.toString();
                }

                // Always log full HTTP status code and error body under tag "EasyParkAI" (NEVER log API key)
                Log.e(TAG, "HTTP " + code + ": " + errorBody);

                if (code == 429) {
                    throw new RetryableApiException(code, "Trop de demandes, réessayez dans une minute.");
                } else if (code == 400 || code == 403 || code == 404) {
                    throw new Exception("Le service IA est mal configuré.");
                } else if (code == 500 || code == 503) {
                    throw new RetryableApiException(code, "Le service IA est indisponible, réessayez plus tard.");
                } else {
                    throw new Exception("Le service IA est indisponible, réessayez plus tard.");
                }
            }
        } catch (RetryableApiException e) {
            throw e;
        } catch (SocketTimeoutException e) {
            Log.e(TAG, "SocketTimeoutException: " + e.getMessage());
            throw new RetryableApiException(0, "Le service IA est indisponible, réessayez plus tard.");
        } catch (IOException e) {
            Log.e(TAG, "IOException: " + e.getMessage());
            throw new Exception("Pas de connexion internet.");
        } catch (Exception e) {
            if (e.getMessage() != null && (e.getMessage().startsWith("Le service") || e.getMessage().startsWith("Pas de") || e.getMessage().startsWith("Trop de"))) {
                throw e;
            }
            Log.e(TAG, "Unexpected Exception: " + e.getMessage());
            throw new Exception("Le service IA est indisponible, réessayez plus tard.");
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    // Build system instructions and JSON request body
    private String buildJsonRequestBody(String userQuery, User profile, Tariff tariff, int freeCars, int freeMotos, String activeSpot) throws Exception {
        String userName = profile != null && profile.getFullName() != null ? profile.getFullName() : "Client";
        String userRole = profile != null && profile.getRole() != null ? profile.getRole() : "client";
        double balance = profile != null ? profile.getBalance() : 0.0;
        long carRate = tariff != null ? tariff.getCarHourlyRateMillimes() : 2000;
        long motoRate = tariff != null ? tariff.getMotoHourlyRateMillimes() : 1000;

        String systemInstructionText = APP_KNOWLEDGE + "\n\n" +
                "LIVE REAL-TIME CONTEXT:\n" +
                "- Current User Name: " + userName + "\n" +
                "- User Role: " + userRole + "\n" +
                "- User Wallet Balance: " + MoneyFormat.format(Math.round(balance * 1000.0)) + "\n" +
                "- Current Hourly Tariffs: Car = " + MoneyFormat.format(carRate) + "/h, Moto = " + MoneyFormat.format(motoRate) + "/h\n" +
                "- Free Spots Available Right Now: " + freeCars + " Car spot(s), " + freeMotos + " Moto spot(s)\n" +
                "- Current Active Reservation/Session: " + activeSpot + "\n\n" +
                "RULES FOR YOUR RESPONSE:\n" +
                "1. Answer in the exact same language as the user's question (French, English, or Arabic).\n" +
                "2. Answer in 2 to 3 short, friendly sentences.\n" +
                "3. Do NOT use markdown, bolding (**), bullet points, or asterisks (*).\n" +
                "4. Use ONLY the information provided in this prompt. If the answer is not in this information, state that you do not know and suggest contacting parking staff.\n" +
                "5. Only answer questions related to EasyPark and parking. For anything else, politely state that you can only help with EasyPark.\n" +
                "6. Never invent prices, spot numbers, or rules.";

        JSONObject requestJson = new JSONObject();

        // 1. systemInstruction
        JSONObject systemTextPart = new JSONObject();
        systemTextPart.put("text", systemInstructionText);
        JSONArray systemParts = new JSONArray();
        systemParts.put(systemTextPart);
        JSONObject systemInstructionObj = new JSONObject();
        systemInstructionObj.put("parts", systemParts);
        requestJson.put("systemInstruction", systemInstructionObj);

        // 2. contents (only user query)
        JSONObject userTextPart = new JSONObject();
        userTextPart.put("text", userQuery);
        JSONArray userParts = new JSONArray();
        userParts.put(userTextPart);
        JSONObject userContentObj = new JSONObject();
        userContentObj.put("role", "user");
        userContentObj.put("parts", userParts);
        JSONArray contentsArray = new JSONArray();
        contentsArray.put(userContentObj);
        requestJson.put("contents", contentsArray);

        // 3. generationConfig (temperature 0.3, maxOutputTokens 300)
        JSONObject generationConfig = new JSONObject();
        generationConfig.put("temperature", 0.3);
        generationConfig.put("maxOutputTokens", 300);
        requestJson.put("generationConfig", generationConfig);

        return requestJson.toString();
    }
}
