package vendor.azenith;

interface IAZenithService {
    const int VERSION = 7;

    int getApiVersion();
    boolean setDisabled(boolean disabled);
    boolean isDisabled();
    boolean setConfig(in String key, in String value);
    boolean addGame(in String pkg);
    boolean removeGame(in String pkg);
    String getGames();
    String getState();

    // v4 — AZenith Space & Sidepanel controls
    String getConfig(in String key);
    boolean setProfile(int mode);
    int getProfile();
    boolean setAutoMode(boolean auto);
    boolean isAutoMode();
    boolean setRefreshRate(int fps);
    String getRefreshRateModes();
    boolean setRenderer(in String renderer);
    boolean setDnd(boolean enabled);
    boolean clearBackgroundApps();

    // v5 — Live FPS, Bypass Charging, Screenshot & Screen Recorder
    int getLiveFps();
    boolean setBypassCharging(boolean enabled);
    boolean isBypassCharging();
    String takeScreenshot();
    boolean startScreenRecord(in String opts);
    boolean stopScreenRecord();
    String getScreenRecordState();

    // v6 — Per-app game overrides
    boolean setAppConfig(in String pkg, in String key, in String value);
    String getAppConfig(in String pkg);

    // v7 — FPS Session Recorder & Touch Macro
    boolean startFpsRecord(in String pkg);
    boolean stopFpsRecord();
    String getFpsRecordState();
    boolean startTouchRecord(in String outPath, in String statusPath, in String stopFlagPath);
    boolean playTouchMacro(in String filePath, float speed, int loopCount, in String stopFlagPath);
    boolean stopTouchMacro();
}
