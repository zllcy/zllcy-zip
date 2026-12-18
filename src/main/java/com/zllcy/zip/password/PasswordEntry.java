package com.zllcy.zip.password;

/** 密码库中的一条记录。 */
public final class PasswordEntry {
    private String id;
    private String label;
    private String password;
    private String note;
    private long createdAt;
    private long lastUsedAt;
    private int useCount;

    /** 供 Gson 反序列化使用。 */
    public PasswordEntry() {
    }

    public PasswordEntry(String id, String label, String password, String note, long createdAt) {
        this.id = id;
        this.label = label;
        this.password = password;
        this.note = note == null ? "" : note;
        this.createdAt = createdAt;
    }

    public String getId() {
        return id;
    }

    void setId(String id) {
        this.id = id;
    }

    public String getLabel() {
        return label == null ? "" : label;
    }

    public void setLabel(String label) {
        this.label = label;
    }

    public String getPassword() {
        return password == null ? "" : password;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    public String getNote() {
        return note == null ? "" : note;
    }

    public void setNote(String note) {
        this.note = note == null ? "" : note;
    }

    public long getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(long createdAt) {
        this.createdAt = createdAt;
    }

    public long getLastUsedAt() {
        return lastUsedAt;
    }

    public void setLastUsedAt(long lastUsedAt) {
        this.lastUsedAt = lastUsedAt;
    }

    public int getUseCount() {
        return useCount;
    }

    public void setUseCount(int useCount) {
        this.useCount = useCount;
    }

    public PasswordEntry copy() {
        PasswordEntry c = new PasswordEntry(id, label, password, note, createdAt);
        c.lastUsedAt = lastUsedAt;
        c.useCount = useCount;
        return c;
    }
}
