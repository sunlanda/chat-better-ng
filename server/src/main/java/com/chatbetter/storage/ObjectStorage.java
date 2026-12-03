package com.chatbetter.storage;

import java.io.InputStream;

public interface ObjectStorage {

    void put(String key, InputStream data, long size, String contentType);

    InputStream get(String key);

    void delete(String key);

    String type();
}
