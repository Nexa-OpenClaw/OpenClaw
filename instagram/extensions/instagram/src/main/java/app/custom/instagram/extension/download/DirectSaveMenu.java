package app.custom.instagram.extension.download;

/**
 * Shared long-press Save menu check for DM Voice Messages and DM Photos/Videos.
 */
@SuppressWarnings("unused")
public final class DirectSaveMenu {
    private DirectSaveMenu() {
    }

    public static boolean offer(int allowed, Object message) {
        if (allowed == 0 && VoiceMessage.offer(0, message)) return true;
        return allowed != 0 || DmMediaSave.offer(0, message);
    }
}
