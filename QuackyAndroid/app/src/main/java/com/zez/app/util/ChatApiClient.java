package com.zez.app.util;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.zez.app.model.ChatConversation;
import com.zez.app.model.ChatMessage;
import com.zez.app.model.ChatUser;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import android.net.Uri;
import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.ConnectionPool;
import okhttp3.Dispatcher;
import okhttp3.MediaType;
import okhttp3.MultipartBody;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

public class ChatApiClient {
    private static final String TAG = "ChatApiClient";
    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");
    private static final Handler mainHandler = new Handler(Looper.getMainLooper());
    private static volatile boolean deviceLinkAttemptedThisSession = false;
    private static final Gson gson = new com.google.gson.GsonBuilder()
            .setFieldNamingPolicy(com.google.gson.FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES)
            .create();

    private static final Dispatcher dispatcher;
    static {
        dispatcher = new Dispatcher();
        dispatcher.setMaxRequests(64);
        dispatcher.setMaxRequestsPerHost(24);
    }

    private static final OkHttpClient client = new OkHttpClient.Builder()
            .dns(BackendFailoverManager.getResilientDns())
            .dispatcher(dispatcher)
            .connectionPool(new ConnectionPool(12, 5, TimeUnit.MINUTES))
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .addInterceptor(BackendFailoverManager.createFailoverInterceptor(null))
            .build();

    public static OkHttpClient getOkHttpClient() {
        return client;
    }

    public interface ChatCallback<T> {
        void onSuccess(T result);
        void onError(String errorMessage);
    }

    public static String getBaseUrl(Context context) {
        String base = PreferencesHelper.getApiUrl(context);
        if (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base;
    }

    public static Request.Builder authedBuilder(Context context, String url) {
        Request.Builder builder = new Request.Builder().url(url);
        String token = PreferencesHelper.getDeviceToken(context);
        if (token != null && !token.trim().isEmpty()) {
            builder.addHeader("Authorization", "Bearer " + token.trim());
        }
        return builder;
    }

    public static String getAbsoluteMediaUrl(Context context, String relativeOrAbsoluteUrl) {
        if (relativeOrAbsoluteUrl == null || relativeOrAbsoluteUrl.trim().isEmpty()) return null;
        String trimmed = relativeOrAbsoluteUrl.trim();
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://") || trimmed.startsWith("content://") || trimmed.startsWith("file://")) {
            return trimmed;
        }
        String base = getBaseUrl(context);
        return base + (trimmed.startsWith("/") ? "" : "/") + trimmed;
    }

    public static class MediaUploadResult {
        public String url;
        public String fileName;
        public long fileSize;
        public String mediaType;
    }

    public static void updateProfile(Context context, String userId, String name, String avatar, String status, ChatCallback<ChatUser> callback) {
        String url = getBaseUrl(context) + "/api/chat/profile";
        JsonObject body = new JsonObject();
        body.addProperty("id", userId);
        if (name != null) body.addProperty("name", name);
        if (avatar != null) body.addProperty("avatar_url", avatar);
        if (status != null) body.addProperty("status_message", status);

        Request.Builder reqBuilder = new Request.Builder()
                .url(url)
                .post(RequestBody.create(body.toString(), JSON));
        String token = PreferencesHelper.getDeviceToken(context);
        if (token != null && !token.trim().isEmpty()) {
            reqBuilder.addHeader("Authorization", "Bearer " + token);
        }
        Request request = reqBuilder.build();

        client.newCall(request).enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                postError(callback, "Update profile failed: " + e.getMessage());
            }

            @Override
            public void onResponse(Call call, Response response) throws IOException {
                if (!response.isSuccessful() || response.body() == null) {
                    postError(callback, "Update profile HTTP " + response.code());
                    return;
                }
                try {
                    String str = response.body().string();
                    JsonObject json = JsonParser.parseString(str).getAsJsonObject();
                    if (json.has("success") && json.get("success").getAsBoolean() && json.has("user")) {
                        ChatUser user = gson.fromJson(json.get("user"), ChatUser.class);
                        postSuccess(callback, user);
                    } else {
                        postError(callback, json.has("error") ? json.get("error").getAsString() : "Update failed.");
                    }
                } catch (Exception e) {
                    postError(callback, "Error: " + e.getMessage());
                }
            }
        });
    }

    /**
     * Deletes the chat account and associated data from the backend (Google Play policy compliance).
     */
    public static void deleteAccount(Context context, String userId, ChatCallback<Boolean> callback) {
        if (userId == null || userId.trim().isEmpty()) {
            postError(callback, "User ID is required.");
            return;
        }
        String url = getBaseUrl(context) + "/api/chat/account/delete";
        JsonObject body = new JsonObject();
        body.addProperty("userId", userId);

        Request.Builder reqBuilder = new Request.Builder()
                .url(url)
                .post(RequestBody.create(body.toString(), JSON));
        String token = PreferencesHelper.getDeviceToken(context);
        if (token != null && !token.trim().isEmpty()) {
            reqBuilder.addHeader("Authorization", "Bearer " + token);
        }
        Request request = reqBuilder.build();

        client.newCall(request).enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                postError(callback, "Failed to connect to server: " + e.getMessage());
            }

            @Override
            public void onResponse(Call call, Response response) throws IOException {
                if (!response.isSuccessful() || response.body() == null) {
                    postError(callback, "Server returned HTTP " + response.code());
                    return;
                }
                try {
                    String str = response.body().string();
                    JsonObject json = JsonParser.parseString(str).getAsJsonObject();
                    if (json.has("success") && json.get("success").getAsBoolean()) {
                        postSuccess(callback, true);
                    } else {
                        postError(callback, json.has("error") ? json.get("error").getAsString() : "Deletion failed.");
                    }
                } catch (Exception e) {
                    postError(callback, "Response error: " + e.getMessage());
                }
            }
        });
    }

    public static void getUserProfile(Context context, String idOrPhone, ChatCallback<ChatUser> callback) {
        if (idOrPhone == null || idOrPhone.trim().isEmpty()) {
            postError(callback, "idOrPhone required");
            return;
        }
        String url = getBaseUrl(context) + "/api/chat/profile/" + Uri.encode(idOrPhone.trim());
        Request request = authedBuilder(context, url)
                .get()
                .build();

        client.newCall(request).enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                postError(callback, "Profile fetch failed: " + e.getMessage());
            }

            @Override
            public void onResponse(Call call, Response response) throws IOException {
                if (!response.isSuccessful() || response.body() == null) {
                    postError(callback, "Profile fetch HTTP " + response.code());
                    return;
                }
                try {
                    String str = response.body().string();
                    JsonObject json = JsonParser.parseString(str).getAsJsonObject();
                    if (json.has("success") && json.get("success").getAsBoolean() && json.has("user")) {
                        ChatUser user = gson.fromJson(json.get("user"), ChatUser.class);
                        postSuccess(callback, user);
                    } else {
                        postError(callback, json.has("error") ? json.get("error").getAsString() : "Profile not found.");
                    }
                } catch (Exception e) {
                    postError(callback, "Parse error: " + e.getMessage());
                }
            }
        });
    }

    public static void uploadChatMedia(Context context, Uri fileUri, String fileName, String mimeType, ChatCallback<MediaUploadResult> callback) {
        new Thread(() -> {
            try {
                InputStream is = context.getContentResolver().openInputStream(fileUri);
                if (is == null) {
                    postError(callback, "Cannot open selected file");
                    return;
                }
                ByteArrayOutputStream baos = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                int len;
                while ((len = is.read(buffer)) != -1) {
                    baos.write(buffer, 0, len);
                }
                is.close();
                byte[] fileBytes = baos.toByteArray();

                String safeName = fileName != null ? fileName : "file_" + System.currentTimeMillis();
                String resolvedMime = mimeType != null ? mimeType : "application/octet-stream";
                CompressedMedia compressed = compressImageToWebp(fileBytes, safeName, resolvedMime, 1600, 82);
                MediaType okMediaType = MediaType.parse(compressed.mimeType);
                RequestBody fileBody = RequestBody.create(compressed.bytes, okMediaType);

                MultipartBody multipartBody = new MultipartBody.Builder()
                        .setType(MultipartBody.FORM)
                        .addFormDataPart("file", compressed.fileName, fileBody)
                        .build();

                String url = getBaseUrl(context) + "/api/chat/upload";
                Request request = authedBuilder(context, url)
                        .post(multipartBody)
                        .build();

                client.newCall(request).enqueue(new Callback() {
                    @Override
                    public void onFailure(Call call, IOException e) {
                        postError(callback, "Upload failed: " + e.getMessage());
                    }

                    @Override
                    public void onResponse(Call call, Response response) throws IOException {
                        if (!response.isSuccessful() || response.body() == null) {
                            postError(callback, "Upload HTTP " + response.code());
                            return;
                        }
                        try {
                            String str = response.body().string();
                            JsonObject json = JsonParser.parseString(str).getAsJsonObject();
                            if (json.has("success") && json.get("success").getAsBoolean() && json.has("url")) {
                                MediaUploadResult res = new MediaUploadResult();
                                res.url = json.get("url").getAsString();
                                if (json.has("fileName")) res.fileName = json.get("fileName").getAsString();
                                if (json.has("fileSize")) res.fileSize = json.get("fileSize").getAsLong();
                                if (json.has("mediaType")) res.mediaType = json.get("mediaType").getAsString();
                                postSuccess(callback, res);
                            } else {
                                postError(callback, json.has("error") ? json.get("error").getAsString() : "Upload failed");
                            }
                        } catch (Exception e) {
                            postError(callback, "Parse error: " + e.getMessage());
                        }
                    }
                });
            } catch (Exception e) {
                postError(callback, "File read error: " + e.getMessage());
            }
        }).start();
    }

    public static void uploadAvatar(Context context, Uri imageUri, String userId, ChatCallback<String> callback) {
        new Thread(() -> {
            try {
                InputStream is = context.getContentResolver().openInputStream(imageUri);
                if (is == null) {
                    postError(callback, "Cannot open image");
                    return;
                }
                ByteArrayOutputStream baos = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                int len;
                while ((len = is.read(buffer)) != -1) {
                    baos.write(buffer, 0, len);
                }
                is.close();
                byte[] fileBytes = baos.toByteArray();
                String rawAvatarName = "avatar_" + System.currentTimeMillis() + ".jpg";
                CompressedMedia compressed = compressImageToWebp(fileBytes, rawAvatarName, "image/jpeg", 512, 82);

                RequestBody fileBody = RequestBody.create(compressed.bytes, MediaType.parse(compressed.mimeType));
                MultipartBody.Builder builder = new MultipartBody.Builder()
                        .setType(MultipartBody.FORM)
                        .addFormDataPart("avatar", compressed.fileName, fileBody);
                if (userId != null) {
                    builder.addFormDataPart("userId", userId);
                }

                String url = getBaseUrl(context) + "/api/chat/upload-avatar";
                Request request = authedBuilder(context, url)
                        .post(builder.build())
                        .build();

                client.newCall(request).enqueue(new Callback() {
                    @Override
                    public void onFailure(Call call, IOException e) {
                        postError(callback, "Avatar upload failed: " + e.getMessage());
                    }

                    @Override
                    public void onResponse(Call call, Response response) throws IOException {
                        if (!response.isSuccessful() || response.body() == null) {
                            postError(callback, "Avatar upload HTTP " + response.code());
                            return;
                        }
                        try {
                            String str = response.body().string();
                            JsonObject json = JsonParser.parseString(str).getAsJsonObject();
                            if (json.has("success") && json.get("success").getAsBoolean() && json.has("avatar_url")) {
                                postSuccess(callback, json.get("avatar_url").getAsString());
                            } else {
                                postError(callback, json.has("error") ? json.get("error").getAsString() : "Avatar upload failed");
                            }
                        } catch (Exception e) {
                            postError(callback, "Parse error: " + e.getMessage());
                        }
                    }
                });
            } catch (Exception e) {
                postError(callback, "Avatar read error: " + e.getMessage());
            }
        }).start();
    }

    public static void resolveDirectContact(Context context, String phone, String name, ChatCallback<ChatUser> callback) {
        String url = getBaseUrl(context) + "/api/chat/direct-contact";
        JsonObject body = new JsonObject();
        body.addProperty("phone_number", phone);
        if (name != null) body.addProperty("name", name);

        Request.Builder reqBuilder = new Request.Builder()
                .url(url)
                .post(RequestBody.create(body.toString(), JSON));
        String token = PreferencesHelper.getDeviceToken(context);
        if (token != null && !token.trim().isEmpty()) {
            reqBuilder.addHeader("Authorization", "Bearer " + token);
        }
        Request request = reqBuilder.build();

        client.newCall(request).enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                postError(callback, "Failed to resolve contact: " + e.getMessage());
            }

            @Override
            public void onResponse(Call call, Response response) throws IOException {
                if (!response.isSuccessful() || response.body() == null) {
                    postError(callback, "HTTP " + response.code());
                    return;
                }
                try {
                    String str = response.body().string();
                    JsonObject json = JsonParser.parseString(str).getAsJsonObject();
                    if (json.has("success") && json.get("success").getAsBoolean() && json.has("user")) {
                        ChatUser user = gson.fromJson(json.get("user"), ChatUser.class);
                        postSuccess(callback, user);
                    } else {
                        postError(callback, json.has("error") ? json.get("error").getAsString() : "Failed to resolve contact");
                    }
                } catch (Exception e) {
                    postError(callback, "Parse error: " + e.getMessage());
                }
            }
        });
    }

    // 1. Register or update chat profile
    public static void registerUser(Context context, String phone, String name, String avatar, String status, ChatCallback<ChatUser> callback) {
        new Thread(() -> {
            String token = PreferencesHelper.getDeviceToken(context);
            if (token == null || token.trim().isEmpty()) {
                ApiClient.registerDeviceSync(context);
                token = PreferencesHelper.getDeviceToken(context);
            }
            String url = getBaseUrl(context) + "/api/chat/register";
            JsonObject body = new JsonObject();
            body.addProperty("phone_number", phone);
            body.addProperty("name", name);
            if (avatar != null) body.addProperty("avatar_url", avatar);
            if (status != null) body.addProperty("status_message", status);

            Request.Builder reqBuilder = new Request.Builder()
                    .url(url)
                    .post(RequestBody.create(body.toString(), JSON));
            if (token != null && !token.trim().isEmpty()) {
                reqBuilder.addHeader("Authorization", "Bearer " + token);
            }

            client.newCall(reqBuilder.build()).enqueue(new Callback() {
                @Override
                public void onFailure(Call call, IOException e) {
                    postError(callback, "Network error: " + e.getMessage());
                }

                @Override
                public void onResponse(Call call, Response response) throws IOException {
                    if (response.code() == 401) {
                        response.close();
                        PreferencesHelper.setDeviceToken(context, null);
                        if (ApiClient.registerDeviceSync(context)) {
                            String freshToken = PreferencesHelper.getDeviceToken(context);
                            if (freshToken != null && !freshToken.trim().isEmpty()) {
                                Request retryReq = reqBuilder.header("Authorization", "Bearer " + freshToken.trim()).build();
                                try (Response retryResp = client.newCall(retryReq).execute()) {
                                    handleRegisterUserResponse(retryResp, callback);
                                    return;
                                } catch (Exception retryErr) {
                                    postError(callback, "Network error: " + retryErr.getMessage());
                                    return;
                                }
                            }
                        }
                        postError(callback, "Registration failed with HTTP 401");
                        return;
                    }
                    try (Response r = response) {
                        handleRegisterUserResponse(r, callback);
                    }
                }
            });
        }).start();
    }

    private static void handleRegisterUserResponse(Response response, ChatCallback<ChatUser> callback) {
        if (!response.isSuccessful() || response.body() == null) {
            postError(callback, "Registration failed with HTTP " + response.code());
            return;
        }
        try {
            String str = response.body().string();
            JsonObject json = JsonParser.parseString(str).getAsJsonObject();
            if (json.has("success") && json.get("success").getAsBoolean() && json.has("user")) {
                ChatUser user = gson.fromJson(json.get("user"), ChatUser.class);
                postSuccess(callback, user);
            } else {
                postError(callback, json.has("error") ? json.get("error").getAsString() : "Registration failed.");
            }
        } catch (Exception e) {
            postError(callback, "Error parsing response: " + e.getMessage());
        }
    }

    /**
     * Ensures the current authenticated device is linked to the locally saved chat profile
     * via POST /api/chat/register with Bearer device token. Safe for background threads.
     */
    public static boolean ensureDeviceLinkedSync(Context context) {
        if (context == null || !ChatPreferencesHelper.isChatRegistered(context)) {
            return false;
        }
        String phone = ChatPreferencesHelper.getUserPhone(context);
        String name = ChatPreferencesHelper.getUserName(context);
        if (phone == null || phone.trim().isEmpty() || name == null || name.trim().isEmpty()) {
            return false;
        }
        String token = PreferencesHelper.getDeviceToken(context);
        if (token == null || token.trim().isEmpty()) {
            ApiClient.registerDeviceSync(context);
            token = PreferencesHelper.getDeviceToken(context);
        }
        if (token == null || token.trim().isEmpty()) {
            return false;
        }
        String cleanPhone = PhoneHelper.normalize(phone.trim());
        if (cleanPhone.isEmpty()) cleanPhone = phone.trim();

        JsonObject body = new JsonObject();
        body.addProperty("phone_number", cleanPhone);
        body.addProperty("name", name.trim());
        String status = ChatPreferencesHelper.getStatusMessage(context);
        if (status != null && !status.trim().isEmpty()) {
            body.addProperty("status_message", status.trim());
        }

        Request req = new Request.Builder()
                .url(getBaseUrl(context) + "/api/chat/register")
                .addHeader("Authorization", "Bearer " + token.trim())
                .post(RequestBody.create(body.toString(), JSON))
                .build();
        try (Response resp = client.newCall(req).execute()) {
            if (!resp.isSuccessful() || resp.body() == null) return false;
            String raw = resp.body().string();
            JsonObject json = JsonParser.parseString(raw).getAsJsonObject();
            if (json.has("success") && json.get("success").getAsBoolean() && json.has("user")) {
                ChatUser user = gson.fromJson(json.get("user"), ChatUser.class);
                if (user != null && user.getId() != null) {
                    ChatPreferencesHelper.saveChatUser(context, user.getId(), user.getPhoneNumber(),
                            user.getName(), user.getAvatarUrl(), user.getStatusMessage());
                }
                deviceLinkAttemptedThisSession = true;
                return true;
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    public static void ensureDeviceLinkedOnceAsync(Context context) {
        if (context == null || deviceLinkAttemptedThisSession || !ChatPreferencesHelper.isChatRegistered(context)) {
            return;
        }
        deviceLinkAttemptedThisSession = true;
        final Context appCtx = context.getApplicationContext();
        new Thread(() -> ensureDeviceLinkedSync(appCtx), "ChatDeviceLink").start();
    }

    // 2. Sync Contacts
    public static class ContactSyncResult {
        public List<ChatUser> registered = new ArrayList<>();
        public List<String> notRegistered = new ArrayList<>();
    }

    public static void syncContacts(Context context, String currentUserId, List<String> phoneNumbers, ChatCallback<ContactSyncResult> callback) {
        String url = getBaseUrl(context) + "/api/chat/sync-contacts";
        JsonObject body = new JsonObject();
        if (currentUserId != null) body.addProperty("current_user_id", currentUserId);

        JsonArray phonesArr = new JsonArray();
        for (String p : phoneNumbers) {
            phonesArr.add(p);
        }
        body.add("phone_numbers", phonesArr);

        Request.Builder reqBuilder = new Request.Builder()
                .url(url)
                .post(RequestBody.create(body.toString(), JSON));
        String token = PreferencesHelper.getDeviceToken(context);
        if (token != null && !token.trim().isEmpty()) {
            reqBuilder.addHeader("Authorization", "Bearer " + token);
        }
        Request request = reqBuilder.build();

        client.newCall(request).enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                postError(callback, "Sync failed: " + e.getMessage());
            }

            @Override
            public void onResponse(Call call, Response response) throws IOException {
                if (!response.isSuccessful() || response.body() == null) {
                    postError(callback, "Sync contacts HTTP " + response.code());
                    return;
                }
                try {
                    String str = response.body().string();
                    JsonObject json = JsonParser.parseString(str).getAsJsonObject();
                    ContactSyncResult result = new ContactSyncResult();
                    if (json.has("registered")) {
                        JsonArray regArr = json.getAsJsonArray("registered");
                        for (int i = 0; i < regArr.size(); i++) {
                            result.registered.add(gson.fromJson(regArr.get(i), ChatUser.class));
                        }
                    }
                    if (json.has("not_registered")) {
                        JsonArray notRegArr = json.getAsJsonArray("not_registered");
                        for (int i = 0; i < notRegArr.size(); i++) {
                            result.notRegistered.add(notRegArr.get(i).getAsString());
                        }
                    }
                    postSuccess(callback, result);
                } catch (Exception e) {
                    postError(callback, "Failed to parse contact sync: " + e.getMessage());
                }
            }
        });
    }

    // 3. Get Conversations for User
    public static void getConversations(Context context, String userId, ChatCallback<List<ChatConversation>> callback) {
        getConversationsInternal(context, userId, true, callback);
    }

    private static void getConversationsInternal(Context context, String userId, boolean allowRetry, ChatCallback<List<ChatConversation>> callback) {
        String url = getBaseUrl(context) + "/api/chat/conversations?userId=" + userId;
        Request request = authedBuilder(context, url).get().build();

        client.newCall(request).enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                postError(callback, "Failed to load chats: " + e.getMessage());
            }

            @Override
            public void onResponse(Call call, Response response) throws IOException {
                try (Response resp = response) {
                    if (!resp.isSuccessful() || resp.body() == null) {
                        if (allowRetry && (resp.code() == 401 || resp.code() == 404)) {
                            if (ApiClient.registerDeviceSync(context)) {
                                getConversationsInternal(context, userId, false, callback);
                                return;
                            }
                        }
                        postError(callback, "HTTP " + resp.code());
                        return;
                    }
                    try {
                        String str = resp.body().string();
                        JsonObject json = JsonParser.parseString(str).getAsJsonObject();
                        List<ChatConversation> list = parseConversationList(json);
                        postSuccess(callback, list);
                    } catch (Exception e) {
                        postError(callback, "Parse error: " + e.getMessage());
                    }
                }
            }
        });
    }

    public static List<ChatConversation> getConversationsSync(Context context, String userId) {
        if (context == null || userId == null) return new ArrayList<>();
        String url = getBaseUrl(context) + "/api/chat/conversations?userId=" + Uri.encode(userId);
        Request request = authedBuilder(context, url).get().build();
        try (Response response = client.newCall(request).execute()) {
            if (!response.isSuccessful() || response.body() == null) {
                return new ArrayList<>();
            }
            String str = response.body().string();
            JsonObject json = JsonParser.parseString(str).getAsJsonObject();
            return parseConversationList(json);
        } catch (Exception e) {
            Log.w(TAG, "getConversationsSync error: " + e.getMessage());
            return new ArrayList<>();
        }
    }

    private static List<ChatConversation> parseConversationList(JsonObject json) {
        List<ChatConversation> list = new ArrayList<>();
        if (json == null || !json.has("conversations")) return list;
        JsonArray arr = json.getAsJsonArray("conversations");
        for (int i = 0; i < arr.size(); i++) {
            JsonObject obj = arr.get(i).getAsJsonObject();
            ChatConversation conv = new ChatConversation();
            if (obj.has("conversation_id") && !obj.get("conversation_id").isJsonNull()) conv.setConversationId(obj.get("conversation_id").getAsString());
            if (obj.has("other_user_id") && !obj.get("other_user_id").isJsonNull()) conv.setOtherUserId(obj.get("other_user_id").getAsString());
            if (obj.has("other_user_name") && !obj.get("other_user_name").isJsonNull()) conv.setOtherUserName(obj.get("other_user_name").getAsString());
            if (obj.has("other_user_phone") && !obj.get("other_user_phone").isJsonNull()) conv.setOtherUserPhone(obj.get("other_user_phone").getAsString());
            if (obj.has("other_user_avatar") && !obj.get("other_user_avatar").isJsonNull()) conv.setOtherUserAvatar(obj.get("other_user_avatar").getAsString());
            if (obj.has("other_user_last_seen") && !obj.get("other_user_last_seen").isJsonNull()) conv.setOtherUserLastSeen(obj.get("other_user_last_seen").getAsString());
            if (obj.has("last_message_text") && !obj.get("last_message_text").isJsonNull()) conv.setLastMessageText(obj.get("last_message_text").getAsString());
            if (obj.has("last_message_time") && !obj.get("last_message_time").isJsonNull()) conv.setLastMessageTime(obj.get("last_message_time").getAsString());
            if (obj.has("unread_count") && !obj.get("unread_count").isJsonNull()) conv.setUnreadCount(obj.get("unread_count").getAsInt());
            if (obj.has("last_message_sender_id") && !obj.get("last_message_sender_id").isJsonNull()) conv.setLastMessageSenderId(obj.get("last_message_sender_id").getAsString());
            if (obj.has("last_message_status") && !obj.get("last_message_status").isJsonNull()) conv.setLastMessageStatus(obj.get("last_message_status").getAsString());
            list.add(conv);
        }
        return list;
    }

    public static class ConversationModeInfo {
        public String conversationId;
        public boolean isSecretMode;
        public String secretSessionId;
        public String secretModeUpdatedAt;
        public String secretModeBy;
    }

    public static class PeerStatus {
        public String userId;
        public boolean isOnline;
        public boolean isTyping;
        public String lastSeen;
        public String avatarUrl;
        public String name;
    }

    public static class MessagesResult {
        public String conversationId = null;
        public String timestamp = null;
        public List<ChatMessage> messages = new ArrayList<>();
        public boolean isSecretMode = false;
        public String secretSessionId = null;
        public PeerStatus peerStatus = null;
    }

    public static class LiveUpdateResult {
        public boolean hasNew = false;
        public boolean timeout = false;
        public List<ChatMessage> messages = new ArrayList<>();
        public boolean hasIncomingCall = false;
        public IncomingCallInfo incomingCall = null;
    }

    public static class PulseResult {
        public boolean endpointUnsupported = false;
        public boolean hasNewMessages = false;
        public boolean hasIncomingCall = false;
        public String incomingCallId = null;
        public String alarmsVersion = null;
    }

    /**
     * Unified 3-in-1 lightweight delta check for fallback polling (chat + call + alarms + backend routing).
     */
    public static PulseResult fetchPulseSync(Context context, String userId, String sinceTimestamp) {
        if (context == null || userId == null) return null;
        StringBuilder sb = new StringBuilder(getBaseUrl(context))
                .append("/api/chat/pulse?userId=").append(Uri.encode(userId));
        if (sinceTimestamp != null && !sinceTimestamp.trim().isEmpty()) {
            sb.append("&since=").append(Uri.encode(sinceTimestamp.trim()));
        }
        Request request = authedBuilder(context, sb.toString()).get().build();
        try (Response response = client.newCall(request).execute()) {
            if (response.code() == 404) {
                PulseResult unsupported = new PulseResult();
                unsupported.endpointUnsupported = true;
                return unsupported;
            }
            if (!response.isSuccessful() || response.body() == null) return null;
            JsonObject json = JsonParser.parseString(response.body().string()).getAsJsonObject();
            if (json.has("routing") && json.get("routing").isJsonObject()) {
                BackendFailoverManager.applyServerRoutingJson(context, json.getAsJsonObject("routing"));
            }
            PulseResult res = new PulseResult();
            res.hasNewMessages = json.has("hasNewMessages") && !json.get("hasNewMessages").isJsonNull() && json.get("hasNewMessages").getAsBoolean();
            res.hasIncomingCall = json.has("hasIncomingCall") && !json.get("hasIncomingCall").isJsonNull() && json.get("hasIncomingCall").getAsBoolean();
            res.incomingCallId = optStr(json, "incomingCallId", null);
            res.alarmsVersion = optStr(json, "alarmsVersion", null);
            return res;
        } catch (Exception e) {
            return null;
        }
    }

    public static LiveUpdateResult listenForLiveUpdatesSync(Context context, String userId) {
        return listenForLiveUpdatesSync(context, userId, null);
    }

    public static LiveUpdateResult listenForLiveUpdatesSync(Context context, String userId, String sinceTimestamp) {
        if (context == null || userId == null) return null;
        // Long-polling must hit a persistent Node/WS host rather than stateless Cloudflare Workers
        String base = BackendFailoverManager.getActiveWsUrl(context);
        if (base == null || base.isEmpty() || BackendFailoverManager.isLocalDevUrl(getBaseUrl(context))) {
            base = getBaseUrl(context);
        }
        StringBuilder sb = new StringBuilder(base)
                .append("/api/chat/live-updates?userId=").append(Uri.encode(userId));
        if (sinceTimestamp != null && !sinceTimestamp.trim().isEmpty()) {
            sb.append("&since=").append(Uri.encode(sinceTimestamp.trim()));
        }
        Request request = authedBuilder(context, sb.toString()).get().build();
        OkHttpClient longPollClient = client.newBuilder()
                .readTimeout(35, TimeUnit.SECONDS)
                .connectTimeout(15, TimeUnit.SECONDS)
                .build();

        try (Response response = longPollClient.newCall(request).execute()) {
            if (!response.isSuccessful() || response.body() == null) {
                return null;
            }
            String str = response.body().string();
            JsonObject json = JsonParser.parseString(str).getAsJsonObject();
            LiveUpdateResult res = new LiveUpdateResult();
            res.hasNew = json.has("hasNew") && json.get("hasNew").getAsBoolean();
            res.timeout = json.has("timeout") && json.get("timeout").getAsBoolean();
            if (res.hasNew && json.has("messages")) {
                JsonArray arr = json.getAsJsonArray("messages");
                for (int i = 0; i < arr.size(); i++) {
                    ChatMessage msg = gson.fromJson(arr.get(i), ChatMessage.class);
                    if (msg != null) res.messages.add(msg);
                }
            }
            if (json.has("hasIncomingCall") && json.get("hasIncomingCall").getAsBoolean()
                    && json.has("incomingCall") && json.get("incomingCall").isJsonObject()) {
                JsonObject ic = json.getAsJsonObject("incomingCall");
                IncomingCallInfo info = new IncomingCallInfo();
                info.id = optStr(ic, "id", null);
                info.callType = optStr(ic, "callType", "video");
                info.callerId = optStr(ic, "callerId", "");
                info.callerName = optStr(ic, "callerName", "Quacky Contact");
                info.callerAvatar = optStr(ic, "callerAvatar", null);
                info.callerPhone = optStr(ic, "callerPhone", null);
                info.startedAt = optStr(ic, "startedAt", null);
                if (info.id != null) {
                    res.hasIncomingCall = true;
                    res.incomingCall = info;
                }
            }
            return res;
        } catch (Exception e) {
            return null;
        }
    }

    // 3b. Mode management for Dual-Mode (Normal <-> Ephemeral Secret) chat
    public static void setConversationMode(Context context, String conversationId, String userId, boolean isSecretMode, ChatCallback<ConversationModeInfo> callback) {
        String url = getBaseUrl(context) + "/api/chat/conversation/" + conversationId + "/mode";
        JsonObject body = new JsonObject();
        body.addProperty("isSecretMode", isSecretMode);
        if (userId != null) body.addProperty("userId", userId);

        Request.Builder reqBuilder = new Request.Builder()
                .url(url)
                .post(RequestBody.create(body.toString(), JSON));
        String token = PreferencesHelper.getDeviceToken(context);
        if (token != null && !token.trim().isEmpty()) {
            reqBuilder.addHeader("Authorization", "Bearer " + token);
        }
        Request request = reqBuilder.build();

        client.newCall(request).enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                postError(callback, "Failed to toggle mode: " + e.getMessage());
            }

            @Override
            public void onResponse(Call call, Response response) throws IOException {
                try (Response resp = response) {
                    if (!resp.isSuccessful() || resp.body() == null) {
                        postError(callback, "HTTP " + resp.code());
                        return;
                    }
                    try {
                        String str = resp.body().string();
                        JsonObject json = JsonParser.parseString(str).getAsJsonObject();
                        ConversationModeInfo info = new ConversationModeInfo();
                        if (json.has("conversationId")) info.conversationId = json.get("conversationId").getAsString();
                        if (json.has("isSecretMode")) info.isSecretMode = json.get("isSecretMode").getAsBoolean();
                        if (json.has("secretSessionId") && !json.get("secretSessionId").isJsonNull()) {
                            info.secretSessionId = json.get("secretSessionId").getAsString();
                        }
                        if (json.has("secretModeUpdatedAt") && !json.get("secretModeUpdatedAt").isJsonNull()) {
                            info.secretModeUpdatedAt = json.get("secretModeUpdatedAt").getAsString();
                        }
                        postSuccess(callback, info);
                    } catch (Exception e) {
                        postError(callback, "Parse error: " + e.getMessage());
                    }
                }
            }
        });
    }

    // 4. Get Messages (supporting dual mode filtering)
    public static void getMessages(Context context, String conversationId, String userId, String otherUserId, int limit, ChatCallback<List<ChatMessage>> callback) {
        getMessages(context, conversationId, userId, otherUserId, limit, "normal", null, new ChatCallback<MessagesResult>() {
            @Override public void onSuccess(MessagesResult result) { callback.onSuccess(result.messages); }
            @Override public void onError(String error) { callback.onError(error); }
        });
    }

    public static void getMessages(Context context, String conversationId, String userId, String otherUserId, int limit, String mode, String secretSessionId, ChatCallback<MessagesResult> callback) {
        getMessagesInternal(context, conversationId, userId, otherUserId, limit, mode, secretSessionId, true, callback);
    }

    private static void getMessagesInternal(Context context, String conversationId, String userId, String otherUserId, int limit, String mode, String secretSessionId, boolean allowRetry, ChatCallback<MessagesResult> callback) {
        StringBuilder sb = new StringBuilder(getBaseUrl(context)).append("/api/chat/messages?");
        if (conversationId != null) sb.append("conversationId=").append(conversationId).append("&");
        if (userId != null) sb.append("userId=").append(userId).append("&");
        if (otherUserId != null) sb.append("otherUserId=").append(otherUserId).append("&");
        if (mode != null) sb.append("mode=").append(mode).append("&");
        if (secretSessionId != null) sb.append("secretSessionId=").append(secretSessionId).append("&");
        sb.append("limit=").append(limit);

        Request request = authedBuilder(context, sb.toString()).get().build();
        client.newCall(request).enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                postError(callback, "Error fetching messages: " + e.getMessage());
            }

            @Override
            public void onResponse(Call call, Response response) throws IOException {
                try (Response resp = response) {
                    if (!resp.isSuccessful() || resp.body() == null) {
                        if (allowRetry && (resp.code() == 401 || resp.code() == 404)) {
                            if (ApiClient.registerDeviceSync(context)) {
                                getMessagesInternal(context, conversationId, userId, otherUserId, limit, mode, secretSessionId, false, callback);
                                return;
                            }
                        }
                        postError(callback, "HTTP " + resp.code());
                        return;
                    }
                    try {
                        String str = resp.body().string();
                        JsonObject json = JsonParser.parseString(str).getAsJsonObject();
                        MessagesResult res = new MessagesResult();
                        if (json.has("conversation_id") && !json.get("conversation_id").isJsonNull()) {
                            res.conversationId = json.get("conversation_id").getAsString();
                        } else if (json.has("conversationId") && !json.get("conversationId").isJsonNull()) {
                            res.conversationId = json.get("conversationId").getAsString();
                        }
                        if (json.has("timestamp") && !json.get("timestamp").isJsonNull()) {
                            res.timestamp = json.get("timestamp").getAsString();
                        }
                        if (json.has("isSecretMode")) res.isSecretMode = json.get("isSecretMode").getAsBoolean();
                        if (json.has("secretSessionId") && !json.get("secretSessionId").isJsonNull()) {
                            res.secretSessionId = json.get("secretSessionId").getAsString();
                        }

                        if (json.has("peer_status") && !json.get("peer_status").isJsonNull()) {
                            JsonObject ps = json.getAsJsonObject("peer_status");
                            PeerStatus peerStatus = new PeerStatus();
                            if (ps.has("userId")) peerStatus.userId = ps.get("userId").getAsString();
                            if (ps.has("isOnline")) peerStatus.isOnline = ps.get("isOnline").getAsBoolean();
                            if (ps.has("isTyping")) peerStatus.isTyping = ps.get("isTyping").getAsBoolean();
                            if (ps.has("lastSeen") && !ps.get("lastSeen").isJsonNull()) peerStatus.lastSeen = ps.get("lastSeen").getAsString();
                            if (ps.has("avatarUrl") && !ps.get("avatarUrl").isJsonNull()) peerStatus.avatarUrl = ps.get("avatarUrl").getAsString();
                            if (ps.has("name") && !ps.get("name").isJsonNull()) peerStatus.name = ps.get("name").getAsString();
                            res.peerStatus = peerStatus;
                        }

                        if (json.has("messages")) {
                            JsonArray arr = json.getAsJsonArray("messages");
                            for (int i = 0; i < arr.size(); i++) {
                                JsonObject m = arr.get(i).getAsJsonObject();
                                ChatMessage msg = gson.fromJson(m, ChatMessage.class);
                                res.messages.add(msg);
                            }
                        }
                        postSuccess(callback, res);
                    } catch (Exception e) {
                        postError(callback, "Parse error: " + e.getMessage());
                    }
                }
            }
        });
    }

    // 5. Send Message (with optional media & mode)
    public static void sendMessage(Context context, String senderId, String receiverId, String text, String mediaUrl, ChatCallback<ChatMessage> callback) {
        sendMessage(context, senderId, receiverId, text, mediaUrl, null, null, null, "normal", null, callback);
    }

    public static void sendMessage(Context context, String senderId, String receiverId, String text, String mediaUrl, String mediaType, String fileName, Long fileSize, ChatCallback<ChatMessage> callback) {
        sendMessage(context, senderId, receiverId, text, mediaUrl, mediaType, fileName, fileSize, "normal", null, callback);
    }

    public static void sendMessage(Context context, String senderId, String receiverId, String text, String mediaUrl, String mediaType, String fileName, Long fileSize, String mode, String secretSessionId, ChatCallback<ChatMessage> callback) {
        sendMessageInternal(context, senderId, receiverId, text, mediaUrl, mediaType, fileName, fileSize, mode, secretSessionId, null, true, callback);
    }

    public static void sendMessage(Context context, String senderId, String receiverId, String text, String mediaUrl, String mediaType, String fileName, Long fileSize, String mode, String secretSessionId, String replyToId, ChatCallback<ChatMessage> callback) {
        sendMessageInternal(context, senderId, receiverId, text, mediaUrl, mediaType, fileName, fileSize, mode, secretSessionId, replyToId, true, callback);
    }

    private static void sendMessageInternal(Context context, String senderId, String receiverId, String text, String mediaUrl, String mediaType, String fileName, Long fileSize, String mode, String secretSessionId, String replyToId, boolean allowRetry, ChatCallback<ChatMessage> callback) {
        String url = getBaseUrl(context) + "/api/chat/messages/send";
        JsonObject body = new JsonObject();
        body.addProperty("sender_id", senderId);
        body.addProperty("receiver_id", receiverId);
        if (text != null) body.addProperty("message_text", text);
        if (mediaUrl != null) body.addProperty("media_url", mediaUrl);
        if (mediaType != null) body.addProperty("media_type", mediaType);
        if (fileName != null) body.addProperty("file_name", fileName);
        if (fileSize != null) body.addProperty("file_size", fileSize);
        if (mode != null) body.addProperty("mode", mode);
        if (secretSessionId != null) body.addProperty("secret_session_id", secretSessionId);
        if (replyToId != null && !replyToId.trim().isEmpty()) body.addProperty("reply_to_id", replyToId.trim());

        Request.Builder reqBuilder = new Request.Builder()
                .url(url)
                .post(RequestBody.create(body.toString(), JSON));
        String token = PreferencesHelper.getDeviceToken(context);
        if (token != null && !token.trim().isEmpty()) {
            reqBuilder.addHeader("Authorization", "Bearer " + token);
        }
        Request request = reqBuilder.build();

        client.newCall(request).enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                postError(callback, "Failed to send: " + e.getMessage());
            }

            @Override
            public void onResponse(Call call, Response response) throws IOException {
                try (Response resp = response) {
                    if (!resp.isSuccessful() || resp.body() == null) {
                        if (allowRetry && (resp.code() == 401 || resp.code() == 404)) {
                            if (ApiClient.registerDeviceSync(context)) {
                                sendMessageInternal(context, senderId, receiverId, text, mediaUrl, mediaType, fileName, fileSize, mode, secretSessionId, replyToId, false, callback);
                                return;
                            }
                        }
                        postError(callback, "Send error HTTP " + resp.code());
                        return;
                    }
                    try {
                        String str = resp.body().string();
                        JsonObject json = JsonParser.parseString(str).getAsJsonObject();
                        if (json.has("success") && json.get("success").getAsBoolean() && json.has("message")) {
                            JsonObject m = json.getAsJsonObject("message");
                            ChatMessage msg = gson.fromJson(m, ChatMessage.class);
                            postSuccess(callback, msg);
                        } else {
                            postError(callback, "Failed to send message.");
                        }
                    } catch (Exception e) {
                        postError(callback, "Parse error: " + e.getMessage());
                    }
                }
            }
        });
    }

    public static void markMessagesAsRead(Context context, String conversationId, String currentUserId) {
        if (conversationId == null || currentUserId == null) return;
        String url = getBaseUrl(context) + "/api/chat/messages/status";
        JsonObject body = new JsonObject();
        body.addProperty("conversation_id", conversationId);
        body.addProperty("receiver_id", currentUserId);
        body.addProperty("status", "read");

        Request.Builder reqBuilder = new Request.Builder()
                .url(url)
                .post(RequestBody.create(body.toString(), JSON));
        String token = PreferencesHelper.getDeviceToken(context);
        if (token != null && !token.trim().isEmpty()) {
            reqBuilder.addHeader("Authorization", "Bearer " + token);
        }
        Request request = reqBuilder.build();
        client.newCall(request).enqueue(new Callback() {
            @Override public void onFailure(Call call, IOException e) {}
            @Override public void onResponse(Call call, Response response) throws IOException { response.close(); }
        });
    }

    public static class IncomingCallInfo {
        public String id;
        public String callType;
        public String callerId;
        public String callerName;
        public String callerAvatar;
        public String callerPhone;
        public String startedAt;
    }

    // 6. Polling for Live Chat Updates
    public static class PollResult {
        public String timestamp;
        public List<ChatMessage> incoming = new ArrayList<>();
        public List<JsonObject> statusUpdates = new ArrayList<>();
        public ConversationModeInfo conversationMode;
        public PeerStatus peerStatus;
        public IncomingCallInfo incomingCall;
    }

    public static void pollUpdates(Context context, String userId, String sinceTimestamp, ChatCallback<PollResult> callback) {
        pollUpdates(context, userId, sinceTimestamp, null, callback);
    }

    public static void pollUpdates(Context context, String userId, String sinceTimestamp, String conversationId, ChatCallback<PollResult> callback) {
        StringBuilder sb = new StringBuilder(getBaseUrl(context)).append("/api/chat/poll?userId=").append(Uri.encode(userId));
        if (sinceTimestamp != null && !sinceTimestamp.isEmpty()) sb.append("&since=").append(Uri.encode(sinceTimestamp));
        if (conversationId != null && !conversationId.isEmpty()) sb.append("&conversationId=").append(Uri.encode(conversationId));

        Request request = authedBuilder(context, sb.toString()).get().build();
        client.newCall(request).enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                postError(callback, e.getMessage());
            }

            @Override
            public void onResponse(Call call, Response response) throws IOException {
                try (Response resp = response) {
                    if (!resp.isSuccessful() || resp.body() == null) {
                        postError(callback, "Poll HTTP " + resp.code());
                        return;
                    }
                try {
                    String str = response.body().string();
                    JsonObject json = JsonParser.parseString(str).getAsJsonObject();
                    PollResult pr = new PollResult();
                    if (json.has("timestamp")) pr.timestamp = json.get("timestamp").getAsString();
                    if (json.has("incoming")) {
                        JsonArray arr = json.getAsJsonArray("incoming");
                        for (int i = 0; i < arr.size(); i++) {
                            pr.incoming.add(gson.fromJson(arr.get(i), ChatMessage.class));
                        }
                    }
                    if (json.has("status_updates")) {
                        JsonArray arr = json.getAsJsonArray("status_updates");
                        for (int i = 0; i < arr.size(); i++) {
                            pr.statusUpdates.add(arr.get(i).getAsJsonObject());
                        }
                    }
                    if (json.has("conversation_mode") && !json.get("conversation_mode").isJsonNull()) {
                        JsonObject cm = json.getAsJsonObject("conversation_mode");
                        ConversationModeInfo cmi = new ConversationModeInfo();
                        if (cm.has("conversationId")) cmi.conversationId = cm.get("conversationId").getAsString();
                        if (cm.has("isSecretMode")) cmi.isSecretMode = cm.get("isSecretMode").getAsBoolean();
                        if (cm.has("secretSessionId") && !cm.get("secretSessionId").isJsonNull()) {
                            cmi.secretSessionId = cm.get("secretSessionId").getAsString();
                        }
                        if (cm.has("secretModeUpdatedAt") && !cm.get("secretModeUpdatedAt").isJsonNull()) {
                            cmi.secretModeUpdatedAt = cm.get("secretModeUpdatedAt").getAsString();
                        }
                        pr.conversationMode = cmi;
                    }
                    if (json.has("peer_status") && !json.get("peer_status").isJsonNull()) {
                        JsonObject ps = json.getAsJsonObject("peer_status");
                        PeerStatus peerStatus = new PeerStatus();
                        if (ps.has("userId")) peerStatus.userId = ps.get("userId").getAsString();
                        if (ps.has("isOnline")) peerStatus.isOnline = ps.get("isOnline").getAsBoolean();
                        if (ps.has("isTyping")) peerStatus.isTyping = ps.get("isTyping").getAsBoolean();
                        if (ps.has("lastSeen") && !ps.get("lastSeen").isJsonNull()) peerStatus.lastSeen = ps.get("lastSeen").getAsString();
                        if (ps.has("avatarUrl") && !ps.get("avatarUrl").isJsonNull()) peerStatus.avatarUrl = ps.get("avatarUrl").getAsString();
                        if (ps.has("name") && !ps.get("name").isJsonNull()) peerStatus.name = ps.get("name").getAsString();
                        pr.peerStatus = peerStatus;
                    }
                    if (json.has("incoming_call") && !json.get("incoming_call").isJsonNull()) {
                        JsonObject ic = json.getAsJsonObject("incoming_call");
                        IncomingCallInfo info = new IncomingCallInfo();
                        if (ic.has("id")) info.id = ic.get("id").getAsString();
                        if (ic.has("callType")) info.callType = ic.get("callType").getAsString();
                        if (ic.has("callerId")) info.callerId = ic.get("callerId").getAsString();
                        if (ic.has("callerName")) info.callerName = ic.get("callerName").getAsString();
                        if (ic.has("callerAvatar") && !ic.get("callerAvatar").isJsonNull()) info.callerAvatar = ic.get("callerAvatar").getAsString();
                        if (ic.has("callerPhone") && !ic.get("callerPhone").isJsonNull()) info.callerPhone = ic.get("callerPhone").getAsString();
                        if (ic.has("startedAt") && !ic.get("startedAt").isJsonNull()) info.startedAt = ic.get("startedAt").getAsString();
                        pr.incomingCall = info;
                    }
                    postSuccess(callback, pr);
                } catch (Exception e) {
                    postError(callback, "Poll parse error: " + e.getMessage());
                }
                }
            }
        });
    }

    // 6b. Send typing indicator status
    public static void sendTypingStatus(Context context, String conversationId, String userId, boolean isTyping, ChatCallback<Void> callback) {
        if (conversationId == null || userId == null) return;
        String url = getBaseUrl(context) + "/api/chat/typing";
        JsonObject body = new JsonObject();
        body.addProperty("conversationId", conversationId);
        body.addProperty("userId", userId);
        body.addProperty("isTyping", isTyping);

        Request.Builder reqBuilder = new Request.Builder()
                .url(url)
                .post(RequestBody.create(body.toString(), JSON));
        String token = PreferencesHelper.getDeviceToken(context);
        if (token != null && !token.trim().isEmpty()) {
            reqBuilder.addHeader("Authorization", "Bearer " + token);
        }
        Request request = reqBuilder.build();

        client.newCall(request).enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                if (callback != null) postError(callback, "Failed to update typing: " + e.getMessage());
            }

            @Override
            public void onResponse(Call call, Response response) throws IOException {
                if (response.body() != null) response.body().close();
                if (callback != null) {
                    if (response.isSuccessful()) postSuccess(callback, null);
                    else postError(callback, "HTTP " + response.code());
                }
            }
        });
    }

    // 7. React with emoji to a message
    public static void reactToMessage(Context context, String messageId, String reaction, String userId, ChatCallback<Void> callback) {
        String url = getBaseUrl(context) + "/api/chat/messages/" + messageId + "/react";
        JsonObject body = new JsonObject();
        body.addProperty("reaction", reaction);
        body.addProperty("userId", userId);

        Request.Builder reqBuilder = new Request.Builder()
                .url(url)
                .post(RequestBody.create(body.toString(), JSON));
        String token = PreferencesHelper.getDeviceToken(context);
        if (token != null && !token.trim().isEmpty()) {
            reqBuilder.addHeader("Authorization", "Bearer " + token);
        }
        Request request = reqBuilder.build();

        client.newCall(request).enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                postError(callback, "Failed to react: " + e.getMessage());
            }

            @Override
            public void onResponse(Call call, Response response) throws IOException {
                if (!response.isSuccessful()) {
                    postError(callback, "HTTP " + response.code());
                    return;
                }
                postSuccess(callback, null);
            }
        });
    }

    // 8. Delete message (for_me or for_everyone)
    public static void deleteMessage(Context context, String messageId, String userId, String type, ChatCallback<Void> callback) {
        String url = getBaseUrl(context) + "/api/chat/messages/" + messageId + "/delete";
        JsonObject body = new JsonObject();
        body.addProperty("userId", userId);
        body.addProperty("type", type);

        Request.Builder reqBuilder = new Request.Builder()
                .url(url)
                .post(RequestBody.create(body.toString(), JSON));
        String token = PreferencesHelper.getDeviceToken(context);
        if (token != null && !token.trim().isEmpty()) {
            reqBuilder.addHeader("Authorization", "Bearer " + token);
        }
        Request request = reqBuilder.build();

        client.newCall(request).enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                postError(callback, "Failed to delete: " + e.getMessage());
            }

            @Override
            public void onResponse(Call call, Response response) throws IOException {
                if (!response.isSuccessful()) {
                    postError(callback, "HTTP " + response.code());
                    return;
                }
                postSuccess(callback, null);
            }
        });
    }

    public static void getCallHistory(Context context, String userId, ChatCallback<List<com.zez.app.model.AppCallItem>> callback) {
        String url = getBaseUrl(context) + "/api/call/history?userId=" + Uri.encode(userId);
        Request request = authedBuilder(context, url).build();
        client.newCall(request).enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                postError(callback, "Network error: " + e.getMessage());
            }

            @Override
            public void onResponse(Call call, Response response) throws IOException {
                if (!response.isSuccessful() || response.body() == null) {
                    postError(callback, "HTTP " + response.code());
                    return;
                }
                try {
                    String str = response.body().string();
                    JsonObject json = JsonParser.parseString(str).getAsJsonObject();
                    if (!json.has("success") || !json.get("success").getAsBoolean()) {
                        postError(callback, json.has("error") ? json.get("error").getAsString() : "Failed to load call history");
                        return;
                    }
                    List<com.zez.app.model.AppCallItem> list = new ArrayList<>();
                    if (json.has("calls") && json.get("calls").isJsonArray()) {
                        JsonArray arr = json.getAsJsonArray("calls");
                        for (int i = 0; i < arr.size(); i++) {
                            JsonObject obj = arr.get(i).getAsJsonObject();
                            com.zez.app.model.AppCallItem item = new com.zez.app.model.AppCallItem();
                            if (obj.has("id")) item.setId(obj.get("id").getAsString());
                            if (obj.has("callType")) item.setCallType(obj.get("callType").getAsString());
                            if (obj.has("direction")) item.setDirection(obj.get("direction").getAsString());
                            if (obj.has("status")) item.setStatus(obj.get("status").getAsString());
                            if (obj.has("peerId") && !obj.get("peerId").isJsonNull()) item.setPeerId(obj.get("peerId").getAsString());
                            if (obj.has("peerName") && !obj.get("peerName").isJsonNull()) item.setPeerName(obj.get("peerName").getAsString());
                            if (obj.has("peerPhone") && !obj.get("peerPhone").isJsonNull()) item.setPeerPhone(obj.get("peerPhone").getAsString());
                            if (obj.has("peerAvatar") && !obj.get("peerAvatar").isJsonNull()) item.setPeerAvatar(obj.get("peerAvatar").getAsString());
                            if (obj.has("startedAt") && !obj.get("startedAt").isJsonNull()) item.setStartedAt(obj.get("startedAt").getAsString());
                            if (obj.has("durationSeconds") && !obj.get("durationSeconds").isJsonNull()) item.setDurationSeconds(obj.get("durationSeconds").getAsInt());
                            list.add(item);
                        }
                    }
                    postSuccess(callback, list);
                } catch (Exception e) {
                    postError(callback, "Parse error: " + e.getMessage());
                }
            }
        });
    }

    // Delete Conversations (Batch or Single) for a user
    public static void deleteConversations(Context context, String userId, List<String> conversationIds, ChatCallback<Void> callback) {
        if (userId == null || conversationIds == null || conversationIds.isEmpty()) {
            postError(callback, "userId and conversationIds required");
            return;
        }
        String url = getBaseUrl(context) + "/api/chat/conversations/delete";
        JsonObject body = new JsonObject();
        body.addProperty("userId", userId);
        JsonArray arr = new JsonArray();
        for (String id : conversationIds) {
            if (id != null && !id.trim().isEmpty()) {
                arr.add(id.trim());
            }
        }
        body.add("conversationIds", arr);

        Request.Builder reqBuilder = new Request.Builder()
                .url(url)
                .post(RequestBody.create(body.toString(), JSON));
        String token = PreferencesHelper.getDeviceToken(context);
        if (token != null && !token.trim().isEmpty()) {
            reqBuilder.addHeader("Authorization", "Bearer " + token);
        }
        Request request = reqBuilder.build();

        client.newCall(request).enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                postError(callback, "Failed to delete chat: " + e.getMessage());
            }

            @Override
            public void onResponse(Call call, Response response) throws IOException {
                if (!response.isSuccessful()) {
                    postError(callback, "Delete chat HTTP " + response.code());
                    return;
                }
                postSuccess(callback, null);
            }
        });
    }

    // Clear messages for a conversation
    public static void clearConversation(Context context, String conversationId, String userId, ChatCallback<Void> callback) {
        if (conversationId == null || userId == null) {
            postError(callback, "conversationId and userId required");
            return;
        }
        String url = getBaseUrl(context) + "/api/chat/conversations/" + Uri.encode(conversationId) + "/clear";
        JsonObject body = new JsonObject();
        body.addProperty("userId", userId);

        Request.Builder reqBuilder = new Request.Builder()
                .url(url)
                .post(RequestBody.create(body.toString(), JSON));
        String token = PreferencesHelper.getDeviceToken(context);
        if (token != null && !token.trim().isEmpty()) {
            reqBuilder.addHeader("Authorization", "Bearer " + token);
        }
        Request request = reqBuilder.build();

        client.newCall(request).enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                postError(callback, "Failed to clear chat: " + e.getMessage());
            }

            @Override
            public void onResponse(Call call, Response response) throws IOException {
                try (Response resp = response) {
                    if (!resp.isSuccessful()) {
                        postError(callback, "Clear chat HTTP " + resp.code());
                        return;
                    }
                    postSuccess(callback, null);
                }
            }
        });
    }

    // ==================== Two-Player Tic Tac Toe Game APIs ====================

    public static class GameState {
        public String id;
        public String conversationId;
        public String gameType;
        public String hostId;
        public String guestId;
        public String hostName;
        public String guestName;
        public String[] board = new String[]{"", "", "", "", "", "", "", "", ""};
        public String currentTurn;
        public String winnerId;
        public int[] winningLine;
        public boolean isDraw;
        public String status;
        public int hostScore;
        public int guestScore;
        public int drawsCount;
        public int roundNumber = 1;
        public boolean guestJoined;
        public int version = 1;
        public String endedBy;
    }

    public static class GameEventsResult {
        public boolean changed;
        public boolean timeout;
        public GameState game;
    }

    private static String optStr(JsonObject obj, String key, String defVal) {
        if (obj == null || !obj.has(key) || obj.get(key).isJsonNull()) return defVal;
        return obj.get(key).getAsString();
    }

    private static GameState parseGameState(JsonObject g) {
        if (g == null) return null;
        GameState s = new GameState();
        s.id = optStr(g, "id", null);
        s.conversationId = optStr(g, "conversationId", null);
        s.gameType = optStr(g, "gameType", "tictactoe");
        s.hostId = optStr(g, "hostId", null);
        s.guestId = optStr(g, "guestId", null);
        s.hostName = optStr(g, "hostName", "Player X");
        s.guestName = optStr(g, "guestName", "Player O");
        if (g.has("board") && g.get("board").isJsonArray()) {
            JsonArray arr = g.getAsJsonArray("board");
            for (int i = 0; i < Math.min(9, arr.size()); i++) {
                s.board[i] = arr.get(i).isJsonNull() ? "" : arr.get(i).getAsString();
            }
        }
        s.currentTurn = optStr(g, "currentTurn", null);
        s.winnerId = optStr(g, "winnerId", null);
        if (g.has("winningLine") && g.get("winningLine").isJsonArray()) {
            JsonArray wl = g.getAsJsonArray("winningLine");
            if (wl.size() >= 3) {
                s.winningLine = new int[]{wl.get(0).getAsInt(), wl.get(1).getAsInt(), wl.get(2).getAsInt()};
            }
        }
        s.isDraw = g.has("isDraw") && !g.get("isDraw").isJsonNull() && g.get("isDraw").getAsBoolean();
        s.status = optStr(g, "status", "waiting");
        s.hostScore = (g.has("hostScore") && !g.get("hostScore").isJsonNull()) ? g.get("hostScore").getAsInt() : 0;
        s.guestScore = (g.has("guestScore") && !g.get("guestScore").isJsonNull()) ? g.get("guestScore").getAsInt() : 0;
        s.drawsCount = (g.has("drawsCount") && !g.get("drawsCount").isJsonNull()) ? g.get("drawsCount").getAsInt() : 0;
        s.roundNumber = (g.has("roundNumber") && !g.get("roundNumber").isJsonNull()) ? g.get("roundNumber").getAsInt() : 1;
        s.guestJoined = g.has("guestJoined") && !g.get("guestJoined").isJsonNull() && g.get("guestJoined").getAsBoolean();
        s.version = (g.has("version") && !g.get("version").isJsonNull()) ? g.get("version").getAsInt() : 1;
        s.endedBy = optStr(g, "endedBy", null);
        return s;
    }

    private static void executeGameCall(Request request, ChatCallback<GameState> callback) {
        client.newCall(request).enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                postError(callback, "Network error: " + e.getMessage());
            }

            @Override
            public void onResponse(Call call, Response response) throws IOException {
                try (Response resp = response) {
                    String str = resp.body() != null ? resp.body().string() : "";
                    try {
                        JsonObject json = !str.isEmpty() ? JsonParser.parseString(str).getAsJsonObject() : new JsonObject();
                        boolean ok = json.has("success") && json.get("success").getAsBoolean();
                        if (resp.isSuccessful() && ok && json.has("game") && json.get("game").isJsonObject()) {
                            postSuccess(callback, parseGameState(json.getAsJsonObject("game")));
                            return;
                        }
                        String errMsg = optStr(json, "error", "Game HTTP " + resp.code());
                        postError(callback, errMsg);
                    } catch (Exception e) {
                        if (resp.code() == 404) {
                            postError(callback, "Deploy backend update to enable live games (HTTP 404)");
                        } else {
                            postError(callback, "Game HTTP " + resp.code());
                        }
                    }
                }
            }
        });
    }

    public static void createGame(Context context, String gameId, String conversationId, String hostId, String guestId, String hostName, String guestName, ChatCallback<GameState> callback) {
        String url = getBaseUrl(context) + "/api/chat/game/create";
        JsonObject body = new JsonObject();
        body.addProperty("gameId", gameId);
        if (conversationId != null) body.addProperty("conversationId", conversationId);
        body.addProperty("hostId", hostId);
        body.addProperty("guestId", guestId);
        body.addProperty("hostName", hostName != null ? hostName : "Player X");
        body.addProperty("guestName", guestName != null ? guestName : "Player O");
        body.addProperty("gameType", "tictactoe");

        Request.Builder reqBuilder = new Request.Builder()
                .url(url)
                .post(RequestBody.create(body.toString(), JSON));
        String token = PreferencesHelper.getDeviceToken(context);
        if (token != null && !token.trim().isEmpty()) {
            reqBuilder.addHeader("Authorization", "Bearer " + token);
        }
        Request request = reqBuilder.build();
        executeGameCall(request, callback);
    }

    public static void joinGame(Context context, String gameId, String userId, ChatCallback<GameState> callback) {
        String url = getBaseUrl(context) + "/api/chat/game/" + Uri.encode(gameId) + "/join";
        JsonObject body = new JsonObject();
        body.addProperty("userId", userId);
        Request.Builder reqBuilder = new Request.Builder()
                .url(url)
                .post(RequestBody.create(body.toString(), JSON));
        String token = PreferencesHelper.getDeviceToken(context);
        if (token != null && !token.trim().isEmpty()) {
            reqBuilder.addHeader("Authorization", "Bearer " + token);
        }
        Request request = reqBuilder.build();
        executeGameCall(request, callback);
    }

    public static void getGame(Context context, String gameId, ChatCallback<GameState> callback) {
        String url = getBaseUrl(context) + "/api/chat/game/" + Uri.encode(gameId);
        Request request = authedBuilder(context, url).header("Cache-Control", "no-cache").get().build();
        executeGameCall(request, callback);
    }

    public static GameEventsResult listenGameEventsSync(Context context, String gameId, int sinceVersion) {
        if (context == null || gameId == null) return null;
        String url = getBaseUrl(context) + "/api/chat/game/" + Uri.encode(gameId) + "/events?sinceVersion=" + sinceVersion;
        Request request = authedBuilder(context, url).header("Cache-Control", "no-cache").get().build();
        OkHttpClient gamePollClient = client.newBuilder()
                .readTimeout(25, TimeUnit.SECONDS)
                .connectTimeout(12, TimeUnit.SECONDS)
                .build();
        try (Response resp = gamePollClient.newCall(request).execute()) {
            if (!resp.isSuccessful() || resp.body() == null) return null;
            String str = resp.body().string();
            JsonObject json = JsonParser.parseString(str).getAsJsonObject();
            GameEventsResult res = new GameEventsResult();
            res.changed = json.has("changed") && json.get("changed").getAsBoolean();
            res.timeout = json.has("timeout") && json.get("timeout").getAsBoolean();
            if (json.has("game") && json.get("game").isJsonObject()) {
                res.game = parseGameState(json.getAsJsonObject("game"));
            }
            return res;
        } catch (Exception e) {
            return null;
        }
    }

    public static void makeGameMove(Context context, String gameId, String userId, int cellIndex, ChatCallback<GameState> callback) {
        String url = getBaseUrl(context) + "/api/chat/game/" + Uri.encode(gameId) + "/move";
        JsonObject body = new JsonObject();
        body.addProperty("userId", userId);
        body.addProperty("cellIndex", cellIndex);
        Request.Builder reqBuilder = new Request.Builder()
                .url(url)
                .post(RequestBody.create(body.toString(), JSON));
        String token = PreferencesHelper.getDeviceToken(context);
        if (token != null && !token.trim().isEmpty()) {
            reqBuilder.addHeader("Authorization", "Bearer " + token);
        }
        Request request = reqBuilder.build();
        executeGameCall(request, callback);
    }

    public static void rematchGame(Context context, String gameId, String userId, ChatCallback<GameState> callback) {
        String url = getBaseUrl(context) + "/api/chat/game/" + Uri.encode(gameId) + "/rematch";
        JsonObject body = new JsonObject();
        if (userId != null) body.addProperty("userId", userId);
        Request.Builder reqBuilder = new Request.Builder()
                .url(url)
                .post(RequestBody.create(body.toString(), JSON));
        String token = PreferencesHelper.getDeviceToken(context);
        if (token != null && !token.trim().isEmpty()) {
            reqBuilder.addHeader("Authorization", "Bearer " + token);
        }
        Request request = reqBuilder.build();
        executeGameCall(request, callback);
    }

    public static void endGame(Context context, String gameId, String userId, ChatCallback<GameState> callback) {
        String url = getBaseUrl(context) + "/api/chat/game/" + Uri.encode(gameId) + "/end";
        JsonObject body = new JsonObject();
        if (userId != null) body.addProperty("userId", userId);
        Request.Builder reqBuilder = new Request.Builder()
                .url(url)
                .post(RequestBody.create(body.toString(), JSON));
        String token = PreferencesHelper.getDeviceToken(context);
        if (token != null && !token.trim().isEmpty()) {
            reqBuilder.addHeader("Authorization", "Bearer " + token);
        }
        Request request = reqBuilder.build();
        executeGameCall(request, callback);
    }

    // ==================== Web QR Login & Linked Devices ====================

    public static class QrPairChallenge {
        public final String challengeId;
        public final String nonce;

        public QrPairChallenge(String challengeId, String nonce) {
            this.challengeId = challengeId;
            this.nonce = nonce;
        }
    }

    public static class LinkedWebDevice {
        public String id;
        public String browserLabel;
        public String ipAddress;
        public String createdAt;
        public String lastActiveAt;
        public String expiresAt;
    }

    public static QrPairChallenge parseWebQrPayload(String rawQr) {
        WebQrPayloadParser.QrPairChallenge parsed = WebQrPayloadParser.parse(rawQr);
        return parsed == null ? null : new QrPairChallenge(parsed.challengeId, parsed.nonce);
    }

    public static void approveWebQrChallenge(Context context, String challengeId, String nonce, ChatCallback<String> callback) {
        String url = getBaseUrl(context) + "/api/chat/web/qr/approve";
        JsonObject body = new JsonObject();
        body.addProperty("challengeId", challengeId);
        body.addProperty("nonce", nonce);
        Request request = authedBuilder(context, url)
                .post(RequestBody.create(body.toString(), JSON))
                .build();
        client.newCall(request).enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                postError(callback, "Network error: " + e.getMessage());
            }

            @Override
            public void onResponse(Call call, Response response) throws IOException {
                String str = response.body() != null ? response.body().string() : "";
                try {
                    JsonObject json = JsonParser.parseString(str).getAsJsonObject();
                    if (response.isSuccessful() && json.has("success") && json.get("success").getAsBoolean()) {
                        String label = json.has("browserLabel") && !json.get("browserLabel").isJsonNull()
                                ? json.get("browserLabel").getAsString()
                                : "Web Browser";
                        postSuccess(callback, label);
                    } else {
                        String err = json.has("error") ? json.get("error").getAsString()
                                : ("HTTP " + response.code());
                        postError(callback, err);
                    }
                } catch (Exception e) {
                    postError(callback, "Approval error (HTTP " + response.code() + ")");
                }
            }
        });
    }

    public static void getLinkedWebDevices(Context context, ChatCallback<List<LinkedWebDevice>> callback) {
        String url = getBaseUrl(context) + "/api/chat/web/devices";
        Request request = authedBuilder(context, url).get().build();
        client.newCall(request).enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                postError(callback, "Failed to load devices: " + e.getMessage());
            }

            @Override
            public void onResponse(Call call, Response response) throws IOException {
                String str = response.body() != null ? response.body().string() : "";
                if (!response.isSuccessful()) {
                    postError(callback, "Linked devices HTTP " + response.code());
                    return;
                }
                try {
                    JsonObject json = JsonParser.parseString(str).getAsJsonObject();
                    List<LinkedWebDevice> list = new ArrayList<>();
                    if (json.has("devices") && json.get("devices").isJsonArray()) {
                        JsonArray arr = json.getAsJsonArray("devices");
                        for (int i = 0; i < arr.size(); i++) {
                            JsonObject obj = arr.get(i).getAsJsonObject();
                            LinkedWebDevice d = new LinkedWebDevice();
                            d.id = obj.has("id") ? obj.get("id").getAsString() : "";
                            d.browserLabel = obj.has("browserLabel") && !obj.get("browserLabel").isJsonNull()
                                    ? obj.get("browserLabel").getAsString() : "Web Browser";
                            d.ipAddress = obj.has("ipAddress") && !obj.get("ipAddress").isJsonNull()
                                    ? obj.get("ipAddress").getAsString() : "";
                            d.createdAt = obj.has("createdAt") && !obj.get("createdAt").isJsonNull()
                                    ? obj.get("createdAt").getAsString() : "";
                            d.lastActiveAt = obj.has("lastActiveAt") && !obj.get("lastActiveAt").isJsonNull()
                                    ? obj.get("lastActiveAt").getAsString() : "";
                            d.expiresAt = obj.has("expiresAt") && !obj.get("expiresAt").isJsonNull()
                                    ? obj.get("expiresAt").getAsString() : "";
                            list.add(d);
                        }
                    }
                    postSuccess(callback, list);
                } catch (Exception e) {
                    postError(callback, "Parse error: " + e.getMessage());
                }
            }
        });
    }

    public static void revokeLinkedWebDevice(Context context, String sessionId, ChatCallback<Boolean> callback) {
        String url = getBaseUrl(context) + "/api/chat/web/devices/" + Uri.encode(sessionId) + "/revoke";
        Request request = authedBuilder(context, url)
                .post(RequestBody.create("{}", JSON))
                .build();
        client.newCall(request).enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                postError(callback, "Logout failed: " + e.getMessage());
            }

            @Override
            public void onResponse(Call call, Response response) {
                if (response.isSuccessful()) {
                    postSuccess(callback, true);
                } else {
                    postError(callback, "Logout HTTP " + response.code());
                }
            }
        });
    }

    public static void revokeAllLinkedWebDevices(Context context, ChatCallback<Boolean> callback) {
        String url = getBaseUrl(context) + "/api/chat/web/devices/revoke-all";
        Request request = authedBuilder(context, url)
                .post(RequestBody.create("{}", JSON))
                .build();
        client.newCall(request).enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                postError(callback, "Logout all failed: " + e.getMessage());
            }

            @Override
            public void onResponse(Call call, Response response) {
                if (response.isSuccessful()) {
                    postSuccess(callback, true);
                } else {
                    postError(callback, "Logout all HTTP " + response.code());
                }
            }
        });
    }

    private static final class CompressedMedia {
        final byte[] bytes;
        final String fileName;
        final String mimeType;

        CompressedMedia(byte[] bytes, String fileName, String mimeType) {
            this.bytes = bytes;
            this.fileName = fileName;
            this.mimeType = mimeType;
        }
    }

    /**
     * Downscales and compresses raster photos (JPEG/PNG/large WebP) to WebP before upload
     * to cut Backblaze B2 storage and mobile data usage. Skips non-images, GIFs, and SVGs.
     */
    @SuppressWarnings("deprecation")
    private static CompressedMedia compressImageToWebp(byte[] rawBytes, String fileName, String mimeType, int maxDim, int quality) {
        if (rawBytes == null || rawBytes.length == 0) {
            return new CompressedMedia(rawBytes, fileName, mimeType);
        }
        String lowerMime = mimeType != null ? mimeType.toLowerCase() : "";
        String lowerName = fileName != null ? fileName.toLowerCase() : "";
        boolean isImage = lowerMime.startsWith("image/")
                || lowerName.endsWith(".jpg") || lowerName.endsWith(".jpeg")
                || lowerName.endsWith(".png") || lowerName.endsWith(".webp");
        if (!isImage || lowerMime.equals("image/gif") || lowerName.endsWith(".gif")
                || lowerMime.equals("image/svg+xml") || lowerName.endsWith(".svg")) {
            return new CompressedMedia(rawBytes, fileName, mimeType);
        }
        if ((lowerMime.equals("image/webp") || lowerName.endsWith(".webp")) && rawBytes.length <= 350 * 1024) {
            return new CompressedMedia(rawBytes, fileName, mimeType);
        }

        Bitmap bitmap = null;
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.length, bounds);
            int srcW = bounds.outWidth;
            int srcH = bounds.outHeight;
            if (srcW <= 0 || srcH <= 0) {
                return new CompressedMedia(rawBytes, fileName, mimeType);
            }

            int sampleSize = 1;
            int largest = Math.max(srcW, srcH);
            while (largest / sampleSize > maxDim * 2) {
                sampleSize *= 2;
            }

            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sampleSize;
            bitmap = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.length, opts);
            if (bitmap == null) {
                return new CompressedMedia(rawBytes, fileName, mimeType);
            }

            int w = bitmap.getWidth();
            int h = bitmap.getHeight();
            if (w > maxDim || h > maxDim) {
                float scale = Math.min((float) maxDim / w, (float) maxDim / h);
                int nw = Math.max(1, Math.round(w * scale));
                int nh = Math.max(1, Math.round(h * scale));
                Bitmap scaled = Bitmap.createScaledBitmap(bitmap, nw, nh, true);
                if (scaled != bitmap) {
                    bitmap.recycle();
                    bitmap = scaled;
                }
            }

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            Bitmap.CompressFormat format = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                    ? Bitmap.CompressFormat.WEBP_LOSSY
                    : Bitmap.CompressFormat.WEBP;
            if (!bitmap.compress(format, quality, out)) {
                return new CompressedMedia(rawBytes, fileName, mimeType);
            }
            byte[] webpBytes = out.toByteArray();
            if (webpBytes.length == 0 || (webpBytes.length >= rawBytes.length && lowerMime.equals("image/webp"))) {
                return new CompressedMedia(rawBytes, fileName, mimeType);
            }
            String baseName = fileName != null ? fileName.replaceFirst("\\.[^.]+$", "") : ("img_" + System.currentTimeMillis());
            Log.d(TAG, "WebP compressed " + rawBytes.length + "B -> " + webpBytes.length + "B (" + baseName + ".webp)");
            return new CompressedMedia(webpBytes, baseName + ".webp", "image/webp");
        } catch (Throwable t) {
            Log.w(TAG, "WebP compression skipped: " + t.getMessage());
            return new CompressedMedia(rawBytes, fileName, mimeType);
        } finally {
            if (bitmap != null && !bitmap.isRecycled()) {
                bitmap.recycle();
            }
        }
    }

    private static <T> void postSuccess(ChatCallback<T> callback, T data) {
        if (callback != null) {
            mainHandler.post(() -> callback.onSuccess(data));
        }
    }

    private static <T> void postError(ChatCallback<T> callback, String error) {
        if (callback != null) {
            mainHandler.post(() -> callback.onError(error));
        }
    }
}
