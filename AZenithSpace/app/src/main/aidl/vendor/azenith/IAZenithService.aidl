package vendor.azenith;

interface IAZenithService {
    const int VERSION = 4;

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
}
