package de.squadsync.updater;

public final class UpdateInfo {

    private final String tagName;
    private final String cleanVersion;
    private final String releaseUrl;
    private final String assetName;
    private final String downloadUrl;

    public UpdateInfo(String tagName, String cleanVersion, String releaseUrl, String assetName, String downloadUrl) {
        this.tagName = tagName;
        this.cleanVersion = cleanVersion;
        this.releaseUrl = releaseUrl;
        this.assetName = assetName;
        this.downloadUrl = downloadUrl;
    }

    public String getTagName() {
        return tagName;
    }

    public String getCleanVersion() {
        return cleanVersion;
    }

    public String getReleaseUrl() {
        return releaseUrl;
    }

    public String getAssetName() {
        return assetName;
    }

    public String getDownloadUrl() {
        return downloadUrl;
    }
}
