package com.zez.app.model;

import com.google.gson.annotations.SerializedName;
import java.io.Serializable;

public class ChatMessage implements Serializable {
    public static final String STATUS_PENDING = "pending";
    public static final String STATUS_SENT = "sent";
    public static final String STATUS_DELIVERED = "delivered";
    public static final String STATUS_READ = "read";
    public static final String STATUS_FAILED = "failed";

    public static final String MODE_NORMAL = "normal";
    public static final String MODE_SECRET = "secret";

    @SerializedName("id")
    private String id;

    @SerializedName("conversation_id")
    private String conversationId;

    @SerializedName("sender_id")
    private String senderId;

    @SerializedName("receiver_id")
    private String receiverId;

    @SerializedName("message_text")
    private String messageText;

    @SerializedName("media_url")
    private String mediaUrl;

    @SerializedName("local_uri")
    private String localUri;

    @SerializedName("media_type")
    private String mediaType;

    @SerializedName("file_name")
    private String fileName;

    @SerializedName("file_size")
    private Long fileSize;

    @SerializedName("sender_name")
    private String senderName;

    @SerializedName("sender_phone")
    private String senderPhone;

    @SerializedName("mode")
    private String mode;

    @SerializedName("secret_session_id")
    private String secretSessionId;

    @SerializedName("status")
    private String status;

    @SerializedName("reaction")
    private String reaction;

    @SerializedName("reply_to_id")
    private String replyToId;

    @SerializedName("is_deleted_for_everyone")
    private Boolean isDeletedForEveryone;

    @SerializedName("is_starred")
    private Boolean isStarred;

    @SerializedName("created_at")
    private String createdAt;

    public ChatMessage() {}

    public ChatMessage(String id, String conversationId, String senderId, String receiverId, String messageText, String mediaUrl, String mediaType, String fileName, Long fileSize, String status, String createdAt) {
        this.id = id;
        this.conversationId = conversationId;
        this.senderId = senderId;
        this.receiverId = receiverId;
        this.messageText = messageText;
        this.mediaUrl = mediaUrl;
        this.mediaType = mediaType;
        this.fileName = fileName;
        this.fileSize = fileSize;
        this.status = status;
        this.createdAt = createdAt;
    }

    public ChatMessage(String id, String conversationId, String senderId, String receiverId, String messageText, String mediaUrl, String status, String createdAt) {
        this(id, conversationId, senderId, receiverId, messageText, mediaUrl, null, null, null, status, createdAt);
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getConversationId() { return conversationId; }
    public void setConversationId(String conversationId) { this.conversationId = conversationId; }

    public String getSenderId() { return senderId; }
    public void setSenderId(String senderId) { this.senderId = senderId; }

    public String getReceiverId() { return receiverId; }
    public void setReceiverId(String receiverId) { this.receiverId = receiverId; }

    public boolean isStarred() { return isStarred != null && isStarred; }
    public void setStarred(boolean starred) { this.isStarred = starred; }

    public String getMessageText() { return messageText; }
    public void setMessageText(String messageText) { this.messageText = messageText; }

    public String getMediaUrl() { return mediaUrl; }
    public void setMediaUrl(String mediaUrl) { this.mediaUrl = mediaUrl; }

    public String getLocalUri() { return localUri; }
    public void setLocalUri(String localUri) { this.localUri = localUri; }

    public String getMediaType() { return mediaType; }
    public void setMediaType(String mediaType) { this.mediaType = mediaType; }

    public String getFileName() { return fileName; }
    public void setFileName(String fileName) { this.fileName = fileName; }

    public Long getFileSize() { return fileSize; }
    public void setFileSize(Long fileSize) { this.fileSize = fileSize; }

    public String getSenderName() { return senderName; }
    public void setSenderName(String senderName) { this.senderName = senderName; }

    public String getSenderPhone() { return senderPhone; }
    public void setSenderPhone(String senderPhone) { this.senderPhone = senderPhone; }

    public String getMode() { return mode != null ? mode : MODE_NORMAL; }
    public void setMode(String mode) { this.mode = mode; }
    public boolean isSecretMode() { return MODE_SECRET.equalsIgnoreCase(this.mode); }

    public String getSecretSessionId() { return secretSessionId; }
    public void setSecretSessionId(String secretSessionId) { this.secretSessionId = secretSessionId; }

    public String getStatus() { return status != null ? status : STATUS_SENT; }
    public void setStatus(String status) { this.status = status; }

    public String getReaction() { return reaction; }
    public void setReaction(String reaction) { this.reaction = reaction; }

    public String getReplyToId() { return replyToId; }
    public void setReplyToId(String replyToId) { this.replyToId = replyToId; }

    /**
     * Parses single or multi-emoji reaction strings (e.g. "❤️" or "👍,❤️" or "👍:2,❤️:1")
     * into ordered display tokens without dropping legacy single-emoji records.
     */
    public static java.util.List<String> parseReactionEmojis(String raw) {
        java.util.List<String> out = new java.util.ArrayList<>();
        if (raw == null || raw.trim().isEmpty()) return out;
        String[] parts = raw.split("[,|]+");
        for (String part : parts) {
            String p = part.trim();
            if (p.isEmpty()) continue;
            int colon = p.indexOf(':');
            String emoji = (colon > 0 ? p.substring(0, colon) : p).trim();
            if (!emoji.isEmpty() && !out.contains(emoji)) {
                out.add(emoji);
            }
        }
        return out;
    }

    /**
     * Toggles an emoji inside a multi-emoji reaction string (max 4 distinct emojis).
     */
    public static String toggleReactionEmoji(String existing, String emoji) {
        if (emoji == null || emoji.trim().isEmpty()) return null;
        String target = emoji.trim();
        java.util.List<String> list = parseReactionEmojis(existing);
        if (list.contains(target)) {
            list.remove(target);
        } else {
            if (list.size() >= 4) {
                list.remove(0);
            }
            list.add(target);
        }
        if (list.isEmpty()) return null;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) sb.append(",");
            sb.append(list.get(i));
        }
        return sb.toString();
    }

    public static String formatReactionPill(String raw) {
        java.util.List<String> emojis = parseReactionEmojis(raw);
        if (emojis.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < emojis.size(); i++) {
            if (i > 0) sb.append(" ");
            sb.append(emojis.get(i));
        }
        if (emojis.size() > 1) {
            sb.append(" ").append(emojis.size());
        }
        return sb.toString();
    }

    public boolean isAudioMessage() {
        if ("audio".equalsIgnoreCase(mediaType)) return true;
        String ref = ((mediaUrl != null ? mediaUrl : "") + " " + (localUri != null ? localUri : "") + " " + (fileName != null ? fileName : "")).toLowerCase(java.util.Locale.ROOT);
        return ref.contains(".m4a") || ref.contains(".mp3") || ref.contains(".wav")
                || ref.contains(".ogg") || ref.contains(".aac") || ref.contains(".opus")
                || ref.contains(".flac") || (ref.contains("voice_") && ref.contains("audio"));
    }

    public boolean isDeletedForEveryone() { return Boolean.TRUE.equals(isDeletedForEveryone); }
    public void setDeletedForEveryone(Boolean deletedForEveryone) { this.isDeletedForEveryone = deletedForEveryone; }

    public String getCreatedAt() { return createdAt; }
    public void setCreatedAt(String createdAt) { this.createdAt = createdAt; }

    public static String formatReply(String sender, String quotedSnippet, String actualText) {
        return formatReply(sender, quotedSnippet, actualText, null);
    }

    public static String formatReply(String sender, String quotedSnippet, String actualText, String quotedMediaUrl) {
        String cleanSender = sender != null ? sender.replace("|", "/").replace("]", ")").trim() : "Contact";
        String cleanSnippet = quotedSnippet != null ? quotedSnippet.replace("\n", " ").replace("|", "/").replace("]", ")").trim() : "";
        if (cleanSnippet.length() > 100) {
            cleanSnippet = cleanSnippet.substring(0, 97) + "...";
        }
        String mediaPart = (quotedMediaUrl != null && !quotedMediaUrl.trim().isEmpty()) ? "|" + quotedMediaUrl.trim().replace("]", ")") : "";
        return "[reply:" + cleanSender + "|" + cleanSnippet + mediaPart + "]\n" + (actualText != null ? actualText : "");
    }

    public static String formatGameInvite(String gameType, String gameId, String hostId, String hostName) {
        String gType = (gameType != null && !gameType.trim().isEmpty()) ? gameType.trim() : "tictactoe";
        String gId = gameId != null ? gameId.replace("|", "").replace("]", "").trim() : "";
        String hId = hostId != null ? hostId.replace("|", "").replace("]", "").trim() : "";
        String hName = hostName != null ? hostName.replace("|", " ").replace("]", ")").trim() : "Friend";
        return "[game:" + gType + "|" + gId + "|" + hId + "|" + hName + "]";
    }

    public static String formatGameSummary(String gameType, String gameId, String summary) {
        String gType = (gameType != null && !gameType.trim().isEmpty()) ? gameType.trim() : "tictactoe";
        String gId = gameId != null ? gameId.replace("|", "").replace("]", "").trim() : "";
        String cleanSum = summary != null ? summary.replace("|", "-").replace("]", ")").trim() : "Match ended";
        return "[game_end:" + gType + "|" + gId + "|" + cleanSum + "]";
    }

    public static String formatContactShare(String name, String phone) {
        String cleanName = (name != null && !name.trim().isEmpty()) ? name.replace("|", " ").replace("]", ")").trim() : "Contact";
        String cleanPhone = phone != null ? phone.replace("|", " ").replace("]", ")").trim() : "";
        return "[contact|" + cleanName + "|" + cleanPhone + "]";
    }

    private String safeCleanTrimmed() {
        String clean = getCleanMessageText();
        return clean != null ? clean.trim() : "";
    }

    public boolean isGameInvite() {
        String clean = safeCleanTrimmed();
        return clean.startsWith("[game:") && clean.endsWith("]");
    }

    public boolean isGameSummary() {
        String clean = safeCleanTrimmed();
        return clean.startsWith("[game_end:") && clean.endsWith("]");
    }

    public boolean isContactCard() {
        String clean = safeCleanTrimmed();
        return clean.startsWith("[contact|") && clean.endsWith("]");
    }

    private String[] splitTagParts(String prefix) {
        String clean = safeCleanTrimmed();
        if (!clean.startsWith(prefix) || !clean.endsWith("]")) return new String[0];
        String inner = clean.substring(prefix.length(), clean.length() - 1);
        return inner.split("\\|", -1);
    }

    public String getGameType() {
        if (isGameInvite()) {
            String[] p = splitTagParts("[game:");
            return p.length > 0 && !p[0].isEmpty() ? p[0] : "tictactoe";
        }
        if (isGameSummary()) {
            String[] p = splitTagParts("[game_end:");
            return p.length > 0 && !p[0].isEmpty() ? p[0] : "tictactoe";
        }
        return "tictactoe";
    }

    public String getGameId() {
        if (isGameInvite()) {
            String[] p = splitTagParts("[game:");
            return p.length > 1 ? p[1] : "";
        }
        if (isGameSummary()) {
            String[] p = splitTagParts("[game_end:");
            return p.length > 1 ? p[1] : "";
        }
        return "";
    }

    public boolean isSnakesLaddersInvite() {
        return isGameInvite() && "snakes_and_ladders".equals(getGameType());
    }

    public boolean isTriangleChainInvite() {
        return isGameInvite() && "triangle_chain".equals(getGameType());
    }

    public String getTriangleChainBoardSize() {
        if (!isGameInvite()) return "STANDARD_61";
        String[] p = splitTagParts("[game:");
        return p.length > 5 && "COMPACT_37".equals(p[5].trim()) ? "COMPACT_37" : "STANDARD_61";
    }

    public long getGameExpiresAtMillis() {
        if (!isGameInvite()) return 0L;
        String[] p = splitTagParts("[game:");
        if (p.length > 4) {
            try { return Long.parseLong(p[4].trim()); } catch (Exception ignored) {}
        }
        return 0L;
    }

    public String getGameHostId() {
        String[] p = splitTagParts("[game:");
        return p.length > 2 ? p[2] : "";
    }

    public String getGameHostName() {
        String[] p = splitTagParts("[game:");
        return p.length > 3 && !p[3].isEmpty() ? p[3] : "Friend";
    }

    public String getGameSummaryText() {
        String[] p = splitTagParts("[game_end:");
        String fallback = "snakes_and_ladders".equals(getGameType())
                ? "Snakes & Ladders match ended"
                : "Tic Tac Toe match ended";
        return p.length > 2 && !p[2].isEmpty() ? p[2] : fallback;
    }

    public String getSharedContactName() {
        String[] p = splitTagParts("[contact|");
        return p.length > 0 && !p[0].isEmpty() ? p[0] : "Contact";
    }

    public String getSharedContactPhone() {
        String[] p = splitTagParts("[contact|");
        return p.length > 1 ? p[1] : "";
    }

    public boolean hasQuotedReply() {
        return messageText != null && messageText.startsWith("[reply:") && messageText.contains("]\n");
    }

    public String getQuotedSender() {
        if (!hasQuotedReply()) return null;
        try {
            int pipeIdx = messageText.indexOf('|');
            if (pipeIdx > 7) {
                return messageText.substring(7, pipeIdx).trim();
            }
        } catch (Exception ignored) {}
        return "Reply";
    }

    public String getQuotedText() {
        if (!hasQuotedReply()) return null;
        try {
            int firstPipe = messageText.indexOf('|');
            int closeIdx = messageText.indexOf("]\n");
            if (firstPipe != -1 && closeIdx > firstPipe) {
                int secondPipe = messageText.indexOf('|', firstPipe + 1);
                int endIdx = (secondPipe != -1 && secondPipe < closeIdx) ? secondPipe : closeIdx;
                String snip = messageText.substring(firstPipe + 1, endIdx).trim();
                if (!snip.isEmpty()) return snip;
            }
        } catch (Exception ignored) {}
        if (getQuotedMediaUrl() != null) {
            String q = getQuotedMediaUrl().toLowerCase();
            if (q.contains(".mp4") || q.contains("video")) return "🎥 Video";
            return "📷 Photo";
        }
        return "Message";
    }

    public String getQuotedMediaUrl() {
        if (!hasQuotedReply()) return null;
        try {
            int firstPipe = messageText.indexOf('|');
            int closeIdx = messageText.indexOf("]\n");
            if (firstPipe != -1 && closeIdx > firstPipe) {
                int secondPipe = messageText.indexOf('|', firstPipe + 1);
                if (secondPipe != -1 && secondPipe < closeIdx) {
                    String url = messageText.substring(secondPipe + 1, closeIdx).trim();
                    if (!url.isEmpty()) return url;
                }
            }
        } catch (Exception ignored) {}
        return null;
    }

    public String getCleanMessageText() {
        if (!hasQuotedReply()) return messageText != null ? messageText : "";
        try {
            int closeIdx = messageText.indexOf("]\n");
            if (closeIdx != -1) {
                return messageText.substring(closeIdx + 2);
            }
        } catch (Exception ignored) {}
        return messageText != null ? messageText : "";
    }

    public String getDisplaySnippet() {
        if (isGameInvite()) {
            return "snakes_and_ladders".equals(getGameType())
                    ? "🎲 Let's play Snakes & Ladders!"
                    : "🎮 Tic Tac Toe Challenge";
        }
        if (isGameSummary()) return "🎮 " + getGameSummaryText();
        if (isContactCard()) return "👤 Contact: " + getSharedContactName();
        String clean = getCleanMessageText();
        if (clean != null && !clean.trim().isEmpty()) {
            return clean.replace("\n", " ").trim();
        }
        String type = mediaType;
        if (type == null && mediaUrl != null) {
            String lower = mediaUrl.toLowerCase();
            if (lower.contains(".jpg") || lower.contains(".jpeg") || lower.contains(".png") || lower.contains(".webp") || lower.contains(".gif") || lower.contains("chat-media") || lower.contains("avatars")) {
                type = "image";
            } else if (lower.contains(".mp4") || lower.contains(".mkv") || lower.contains(".mov") || lower.contains(".3gp") || lower.contains("videos")) {
                type = "video";
            } else {
                type = "file";
            }
        }
        if (type != null) {
            if ("image".equalsIgnoreCase(type)) return "📷 Photo";
            if ("video".equalsIgnoreCase(type)) return "🎥 Video";
            return "📎 File";
        }
        if (fileName != null && !fileName.isEmpty()) return "📄 " + fileName;
        return "Message";
    }
}
