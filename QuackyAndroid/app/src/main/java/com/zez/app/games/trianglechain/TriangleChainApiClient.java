package com.zez.app.games.trianglechain;

import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.zez.app.util.ApiClient;
import com.zez.app.util.ChatApiClient;
import com.zez.app.util.PreferencesHelper;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

public final class TriangleChainApiClient {

    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");
    private static final Handler mainHandler = new Handler(Looper.getMainLooper());

    private TriangleChainApiClient() {}

    public interface ApiCallback<T> {
        void onSuccess(T data);
        void onError(String message, int httpCode, String code);
    }

    private static String baseUrl(Context context) {
        return ChatApiClient.getBaseUrl(context) + "/api/games/triangle-chain";
    }

    private static OkHttpClient client() {
        return ChatApiClient.getOkHttpClient();
    }

    private static Request.Builder authedBuilder(Context ctx, String url, String userId) {
        Request.Builder builder = new Request.Builder().url(url);
        if (userId != null) {
            builder.addHeader("X-User-Id", userId);
        }
        String token = PreferencesHelper.getDeviceToken(ctx);
        if (token != null && !token.trim().isEmpty()) {
            builder.addHeader("Authorization", "Bearer " + token.trim());
        }
        return builder;
    }

    public static void createInvitation(Context ctx, String senderId, String receiverId,
                                        String conversationId, String boardSize,
                                        ApiCallback<TriangleChainModels.Invitation> cb) {
        JsonObject body = new JsonObject();
        body.addProperty("senderId", senderId);
        body.addProperty("receiverId", receiverId);
        if (conversationId != null) body.addProperty("conversationId", conversationId);
        body.addProperty("boardSize", TriangleChainBoardConfig.normalizeBoardSize(boardSize));

        Request req = authedBuilder(ctx, baseUrl(ctx) + "/invitations", senderId)
                .post(RequestBody.create(body.toString(), JSON))
                .build();

        enqueueJson(ctx, req, json -> parseInvitation(json.getAsJsonObject("invitation")), cb);
    }

    public static void acceptInvitation(Context ctx, String invitationId, String userId,
                                        ApiCallback<TriangleChainModels.InvitationEventsResult> cb) {
        JsonObject body = new JsonObject();
        body.addProperty("userId", userId);
        Request req = authedBuilder(ctx, baseUrl(ctx) + "/invitations/" + Uri.encode(invitationId) + "/accept", userId)
                .post(RequestBody.create(body.toString(), JSON))
                .build();

        enqueueJson(req, json -> {
            TriangleChainModels.InvitationEventsResult res = new TriangleChainModels.InvitationEventsResult();
            res.changed = true;
            if (json.has("invitation") && json.get("invitation").isJsonObject()) {
                res.invitation = parseInvitation(json.getAsJsonObject("invitation"));
            }
            if (json.has("session") && json.get("session").isJsonObject()) {
                res.session = parseSession(json.getAsJsonObject("session"));
            }
            return res;
        }, cb);
    }

    public static void declineInvitation(Context ctx, String invitationId, String userId,
                                         ApiCallback<TriangleChainModels.Invitation> cb) {
        JsonObject body = new JsonObject();
        body.addProperty("userId", userId);
        Request req = authedBuilder(ctx, baseUrl(ctx) + "/invitations/" + Uri.encode(invitationId) + "/decline", userId)
                .post(RequestBody.create(body.toString(), JSON))
                .build();

        enqueueJson(ctx, req, json -> parseInvitation(json.getAsJsonObject("invitation")), cb);
    }

    public static void getInvitation(Context ctx, String invitationId, String userId,
                                     ApiCallback<TriangleChainModels.InvitationEventsResult> cb) {
        Request req = authedBuilder(ctx, baseUrl(ctx) + "/invitations/" + Uri.encode(invitationId) + "?userId=" + Uri.encode(userId), userId)
                .get()
                .build();

        enqueueJson(req, json -> {
            TriangleChainModels.InvitationEventsResult res = new TriangleChainModels.InvitationEventsResult();
            if (json.has("invitation") && json.get("invitation").isJsonObject()) {
                res.invitation = parseInvitation(json.getAsJsonObject("invitation"));
            }
            if (json.has("session") && json.get("session").isJsonObject()) {
                res.session = parseSession(json.getAsJsonObject("session"));
            }
            return res;
        }, cb);
    }

    public static void getSession(Context ctx, String gameId, String userId,
                                  ApiCallback<TriangleChainModels.SessionState> cb) {
        Request req = authedBuilder(ctx, baseUrl(ctx) + "/" + Uri.encode(gameId) + "?userId=" + Uri.encode(userId), userId)
                .get()
                .build();
        enqueueJson(req, json -> parseSession(json.getAsJsonObject("session")), cb);
    }

    public static void reconnect(Context ctx, String gameId, String userId,
                                 ApiCallback<TriangleChainModels.SessionState> cb) {
        JsonObject body = new JsonObject();
        body.addProperty("userId", userId);
        Request req = authedBuilder(ctx, baseUrl(ctx) + "/" + Uri.encode(gameId) + "/reconnect", userId)
                .post(RequestBody.create(body.toString(), JSON))
                .build();
        enqueueJson(req, json -> parseSession(json.getAsJsonObject("session")), cb);
    }

    public static void submitMove(Context ctx, String gameId, String userId, String actionId,
                                  int startPegId, int endPegId,
                                  ApiCallback<TriangleChainModels.SessionState> cb) {
        JsonObject body = new JsonObject();
        body.addProperty("userId", userId);
        body.addProperty("actionId", actionId);
        body.addProperty("startPegId", startPegId);
        body.addProperty("endPegId", endPegId);
        Request req = authedBuilder(ctx, baseUrl(ctx) + "/" + Uri.encode(gameId) + "/move", userId)
                .post(RequestBody.create(body.toString(), JSON))
                .build();
        enqueueJson(req, json -> parseSession(json.getAsJsonObject("session")), cb);
    }

    public static void rematch(Context ctx, String gameId, String userId,
                               ApiCallback<TriangleChainModels.SessionState> cb) {
        JsonObject body = new JsonObject();
        body.addProperty("userId", userId);
        Request req = authedBuilder(ctx, baseUrl(ctx) + "/" + Uri.encode(gameId) + "/rematch", userId)
                .post(RequestBody.create(body.toString(), JSON))
                .build();
        enqueueJson(req, json -> parseSession(json.getAsJsonObject("session")), cb);
    }

    public static void resign(Context ctx, String gameId, String userId,
                              ApiCallback<TriangleChainModels.SessionState> cb) {
        JsonObject body = new JsonObject();
        body.addProperty("userId", userId);
        Request req = authedBuilder(ctx, baseUrl(ctx) + "/" + Uri.encode(gameId) + "/resign", userId)
                .post(RequestBody.create(body.toString(), JSON))
                .build();
        enqueueJson(req, json -> parseSession(json.getAsJsonObject("session")), cb);
    }

    public static void notifyDisconnectBestEffort(Context ctx, String gameId, String userId) {
        if (gameId == null || userId == null) return;
        JsonObject body = new JsonObject();
        body.addProperty("userId", userId);
        Request req = authedBuilder(ctx, baseUrl(ctx) + "/" + Uri.encode(gameId) + "/disconnect", userId)
                .post(RequestBody.create(body.toString(), JSON))
                .build();
        client().newCall(req).enqueue(new Callback() {
            @Override public void onFailure(Call call, IOException e) {}
            @Override public void onResponse(Call call, Response response) { response.close(); }
        });
    }

    public static TriangleChainModels.InvitationEventsResult listenInvitationEventsSync(
            Context ctx, String invitationId, String userId) {
        OkHttpClient longPoll = client().newBuilder().readTimeout(28, TimeUnit.SECONDS).build();
        Request req = authedBuilder(ctx, baseUrl(ctx) + "/invitations/" + Uri.encode(invitationId) + "/events?userId=" + Uri.encode(userId), userId)
                .get()
                .build();
        try (Response resp = longPoll.newCall(req).execute()) {
            if (!resp.isSuccessful() || resp.body() == null) return null;
            JsonObject json = JsonParser.parseString(resp.body().string()).getAsJsonObject();
            TriangleChainModels.InvitationEventsResult res = new TriangleChainModels.InvitationEventsResult();
            res.changed = json.has("changed") && json.get("changed").getAsBoolean();
            res.timeout = json.has("timeout") && json.get("timeout").getAsBoolean();
            if (json.has("invitation") && json.get("invitation").isJsonObject()) {
                res.invitation = parseInvitation(json.getAsJsonObject("invitation"));
            }
            if (json.has("session") && json.get("session").isJsonObject()) {
                res.session = parseSession(json.getAsJsonObject("session"));
            }
            return res;
        } catch (Exception e) {
            return null;
        }
    }

    public static TriangleChainModels.SessionEventsResult listenSessionEventsSync(
            Context ctx, String gameId, String userId, int sinceVersion) {
        OkHttpClient longPoll = client().newBuilder().readTimeout(28, TimeUnit.SECONDS).build();
        Request req = authedBuilder(ctx, baseUrl(ctx) + "/" + Uri.encode(gameId) + "/events?userId=" + Uri.encode(userId) + "&sinceVersion=" + sinceVersion, userId)
                .get()
                .build();
        try (Response resp = longPoll.newCall(req).execute()) {
            if (!resp.isSuccessful() || resp.body() == null) return null;
            JsonObject json = JsonParser.parseString(resp.body().string()).getAsJsonObject();
            TriangleChainModels.SessionEventsResult res = new TriangleChainModels.SessionEventsResult();
            res.changed = json.has("changed") && json.get("changed").getAsBoolean();
            res.timeout = json.has("timeout") && json.get("timeout").getAsBoolean();
            if (json.has("session") && json.get("session").isJsonObject()) {
                res.session = parseSession(json.getAsJsonObject("session"));
            }
            return res;
        } catch (Exception e) {
            return null;
        }
    }

    private interface JsonMapper<T> {
        T map(JsonObject root);
    }

    private static <T> void enqueueJson(Request req, JsonMapper<T> mapper, ApiCallback<T> cb) {
        enqueueJson(null, req, mapper, cb, true);
    }

    private static <T> void enqueueJson(Context ctx, Request req, JsonMapper<T> mapper, ApiCallback<T> cb) {
        enqueueJson(ctx, req, mapper, cb, true);
    }

    private static <T> void enqueueJson(Context ctx, Request req, JsonMapper<T> mapper, ApiCallback<T> cb, boolean allowLinkRetry) {
        client().newCall(req).enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                if (cb == null) return;
                mainHandler.post(() -> cb.onError(e.getMessage() != null ? e.getMessage() : "Network error", 0, "NETWORK"));
            }

            @Override
            public void onResponse(Call call, Response response) throws IOException {
                String raw = response.body() != null ? response.body().string() : "";
                int codeInt = response.code();
                response.close();
                try {
                    JsonObject json = raw.isEmpty() ? new JsonObject() : JsonParser.parseString(raw).getAsJsonObject();
                    if (!response.isSuccessful() || (json.has("success") && !json.get("success").getAsBoolean())) {
                        String msg = str(json, "error", "Request failed (" + codeInt + ")");
                        String code = str(json, "code", "HTTP_" + codeInt);
                        if (allowLinkRetry && ctx != null && "CHAT_PROFILE_NOT_LINKED".equals(code)
                                && ChatApiClient.ensureDeviceLinkedSync(ctx)) {
                            String freshToken = PreferencesHelper.getDeviceToken(ctx);
                            Request.Builder retryBuilder = req.newBuilder();
                            if (freshToken != null && !freshToken.trim().isEmpty()) {
                                retryBuilder.header("Authorization", "Bearer " + freshToken.trim());
                            }
                            enqueueJson(ctx, retryBuilder.build(), mapper, cb, false);
                            return;
                        }
                        if (cb != null) mainHandler.post(() -> cb.onError(msg, codeInt, code));
                        return;
                    }
                    T mapped = mapper.map(json);
                    if (cb != null) mainHandler.post(() -> cb.onSuccess(mapped));
                } catch (Exception ex) {
                    if (cb != null) mainHandler.post(() -> cb.onError("Invalid server response", codeInt, "PARSE_ERROR"));
                }
            }
        });
    }

    private static TriangleChainModels.Invitation parseInvitation(JsonObject obj) {
        TriangleChainModels.Invitation inv = new TriangleChainModels.Invitation();
        inv.id = str(obj, "id", null);
        inv.senderId = str(obj, "sender_id", null);
        inv.receiverId = str(obj, "receiver_id", null);
        inv.senderName = str(obj, "sender_name", "Player 1");
        inv.receiverName = str(obj, "receiver_name", "Player 2");
        inv.conversationId = str(obj, "conversation_id", null);
        inv.boardSize = TriangleChainBoardConfig.normalizeBoardSize(str(obj, "board_size", TriangleChainBoardConfig.BOARD_STANDARD_61));
        inv.status = str(obj, "status", "PENDING");
        inv.gameId = str(obj, "game_id", null);
        return inv;
    }

    private static TriangleChainModels.SessionState parseSession(JsonObject obj) {
        TriangleChainModels.SessionState s = new TriangleChainModels.SessionState();
        s.id = str(obj, "id", null);
        s.conversationId = str(obj, "conversationId", null);
        s.invitationId = str(obj, "invitationId", null);
        s.boardSize = TriangleChainBoardConfig.normalizeBoardSize(str(obj, "boardSize", TriangleChainBoardConfig.BOARD_STANDARD_61));
        s.targetScore = obj.has("targetScore") ? obj.get("targetScore").getAsInt() : 21;
        s.status = str(obj, "status", "ACTIVE");
        s.currentTurnIndex = obj.has("currentTurnIndex") ? obj.get("currentTurnIndex").getAsInt() : 0;
        s.currentTurnPlayerId = str(obj, "currentTurnPlayerId", null);
        s.winnerId = str(obj, "winnerId", null);
        s.isDraw = obj.has("isDraw") && !obj.get("isDraw").isJsonNull() && obj.get("isDraw").getAsBoolean();
        s.resignedBy = str(obj, "resignedBy", null);
        s.stateVersion = obj.has("stateVersion") ? obj.get("stateVersion").getAsInt() : 1;

        if (obj.has("players") && obj.get("players").isJsonArray()) {
            for (JsonElement el : obj.getAsJsonArray("players")) {
                JsonObject po = el.getAsJsonObject();
                TriangleChainModels.PlayerState ps = new TriangleChainModels.PlayerState();
                ps.userId = str(po, "userId", null);
                ps.name = str(po, "name", "Player");
                ps.seatIndex = po.has("seatIndex") ? po.get("seatIndex").getAsInt() : 0;
                ps.color = str(po, "color", ps.seatIndex == 0 ? "#2563EB" : "#EF4444");
                ps.score = po.has("score") ? po.get("score").getAsInt() : 0;
                ps.connectedStatus = str(po, "connectedStatus", "ONLINE");
                s.players.add(ps);
            }
        }

        if (obj.has("coveredEdges") && obj.get("coveredEdges").isJsonArray()) {
            for (JsonElement el : obj.getAsJsonArray("coveredEdges")) {
                s.coveredEdges.add(el.getAsInt());
            }
        }

        if (obj.has("triangleOwners") && obj.get("triangleOwners").isJsonObject()) {
            for (Map.Entry<String, JsonElement> entry : obj.getAsJsonObject("triangleOwners").entrySet()) {
                try {
                    s.triangleOwners.put(Integer.parseInt(entry.getKey()), entry.getValue().getAsInt());
                } catch (Exception ignored) {}
            }
        }

        if (obj.has("placedBands") && obj.get("placedBands").isJsonArray()) {
            for (JsonElement el : obj.getAsJsonArray("placedBands")) {
                JsonObject bo = el.getAsJsonObject();
                TriangleChainModels.PlacedBand pb = new TriangleChainModels.PlacedBand();
                pb.startPegId = bo.get("startPegId").getAsInt();
                pb.endPegId = bo.get("endPegId").getAsInt();
                pb.playerIndex = bo.has("playerIndex") ? bo.get("playerIndex").getAsInt() : 0;
                pb.playerId = str(bo, "playerId", null);
                s.placedBands.add(pb);
            }
        }

        if (obj.has("lastMove") && obj.get("lastMove").isJsonObject()) {
            JsonObject mo = obj.getAsJsonObject("lastMove");
            TriangleChainModels.MoveRecord mr = new TriangleChainModels.MoveRecord();
            mr.actionId = str(mo, "actionId", null);
            mr.playerId = str(mo, "playerId", null);
            mr.startPegId = mo.get("startPegId").getAsInt();
            mr.endPegId = mo.get("endPegId").getAsInt();
            mr.stateVersion = mo.has("stateVersion") ? mo.get("stateVersion").getAsInt() : s.stateVersion;
            if (mo.has("claimedTriangleIds") && mo.get("claimedTriangleIds").isJsonArray()) {
                JsonArray arr = mo.getAsJsonArray("claimedTriangleIds");
                for (JsonElement el : arr) mr.claimedTriangleIds.add(el.getAsInt());
            }
            s.lastMove = mr;
        }
        return s;
    }

    private static String str(JsonObject obj, String key, String fallback) {
        if (obj == null || !obj.has(key) || obj.get(key).isJsonNull()) return fallback;
        return obj.get(key).getAsString();
    }
}
