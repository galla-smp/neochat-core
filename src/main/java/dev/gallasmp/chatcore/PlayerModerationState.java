package dev.gallasmp.chatcore;

record PlayerModerationState(boolean loaded, int spamScore, MuteRecord mute) {
    static PlayerModerationState loading() {
        return new PlayerModerationState(false, 0, null);
    }
}
