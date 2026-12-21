package com.phuwmc.core.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

class CheckupTest {

    @Test
    void aDatabaseThatWontOpenIsExplainedInWordsTheOwnerCanActOn() {
        // The real message from a host whose database names have a prefix.
        String prefix = Checkup.explain("java.sql.SQLSyntaxErrorException: (conn=12958) Access denied for user 'u_abc'@'%' to database 'ngplayers'", true);
        assertTrue(prefix.contains("full name") && prefix.contains("prefix"), prefix);
        String password = Checkup.explain("java.sql.SQLInvalidAuthorizationSpecException: Access denied for user 'u_abc'@'10.0.0.1' (using password: YES)", true);
        assertTrue(password.contains("user or password"), password);
        assertTrue(Checkup.explain("java.sql.SQLSyntaxErrorException: Unknown database 'x'", true).contains("no MySQL database with the name"));
        assertTrue(Checkup.explain("java.sql.SQLNonTransientConnectionException: Socket fail to connect to host:db.example.com, port:3306. Connection refused", true)
                .contains("'host' and 'port'"));
        assertTrue(Checkup.explain(null, true).contains("MySQL"));
        assertTrue(Checkup.explain("java.nio.file.AccessDeniedException: data/phuwmc.db", false).contains("data/phuwmc.db"));
        assertTrue(Checkup.explain("something new", true).contains("something new"), "an unknown reason is shown as it is");
    }
}
