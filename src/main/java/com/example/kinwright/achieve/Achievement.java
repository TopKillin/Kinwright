package com.example.kinwright.achieve;

/**
 * Something a kin can earn once, by doing something often enough.
 *
 * @param id     its key in achievements.json
 * @param amount how many of {@link #counter} it takes
 */
public record Achievement(String id, String title, String description, Counter counter, long amount) {}
