package com.olp.service;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class K3ReadingWritingSeedTest {

    private static final Path V24_PATH = Path.of("src/main/resources/db/migration/V24__seed_k3_reading_writing.sql");
    private static final Path DB_SEED_PATH = Path.of("../db/03-seed.sql");

    @Test
    void v24MirrorsIntoDbSeedWithAllBandsAndSkills() throws Exception {
        String v24 = Files.readString(V24_PATH);
        String dbSeed = Files.readString(DB_SEED_PATH);

        assertFalse(v24.contains("\r\n"), "V24 migration must use LF line endings");
        assertTrue(v24.contains("'K-3 Reading Foundations'"));
        assertTrue(v24.contains("'K-3 Writing Foundations'"));
        assertTrue(v24.contains("'4-5'"));
        assertTrue(v24.contains("'6-7'"));
        assertTrue(v24.contains("'8-9'"));

        for (String slug : List.of(
                "letter-sounds", "cvc-short-vowels", "silent-e-words", "digraphs-sh-th-ch", "vowel-teams", "reading-fluency",
                "letter-tracing-bd", "letter-tracing-pq", "cvc-spelling", "phonetic-spelling", "silent-e-spelling"
        )) {
            assertTrue(v24.contains("'" + slug + "'"), "Missing slug in V24: " + slug);
            assertTrue(dbSeed.contains("'" + slug + "'"), "Missing slug in db/03-seed.sql: " + slug);
        }
    }
}
