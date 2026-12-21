package com.phuwmc.core.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * PHUWMC's SQL is written for SQLite. With {@code storage.type: mysql} the same statements go to
 * MySQL or MariaDB through {@link #toMySql}, which rewrites the few SQLite-only forms PHUWMC uses:
 * <ul>
 *   <li>{@code INSERT OR IGNORE} / {@code INSERT OR REPLACE} to {@code INSERT IGNORE} / {@code REPLACE}</li>
 *   <li>{@code ON CONFLICT(..) DO UPDATE SET a = excluded.a} to {@code ON DUPLICATE KEY UPDATE a = VALUES(a)}</li>
 *   <li>two-argument {@code MAX(a, b)} / {@code MIN(a, b)} to {@code GREATEST} / {@code LEAST}</li>
 *   <li>{@code CAST(x AS INTEGER)} to {@code CAST(x AS SIGNED)}</li>
 * </ul>
 * One difference no rewrite can fix: MySQL applies the assignments of an upsert one after another,
 * SQLite all at once. So an assignment must never read a column that an earlier one in the same
 * statement changed (write those first). {@link #toMySqlSchema} turns the schema's types into MySQL's.
 */
public final class Sql {

    private Sql() {
    }

    private static final Pattern INSERT_OR = Pattern.compile("(?i)\\bINSERT\\s+OR\\s+(IGNORE|REPLACE)\\s+INTO\\b");
    private static final Pattern ON_CONFLICT_UPDATE = Pattern.compile("(?is)\\bON\\s+CONFLICT\\s*\\([^)]*\\)\\s*DO\\s+UPDATE\\s+SET\\b");
    private static final Pattern ON_CONFLICT_NOTHING = Pattern.compile("(?is)\\s*\\bON\\s+CONFLICT\\s*(\\([^)]*\\))?\\s*DO\\s+NOTHING\\b");
    private static final Pattern EXCLUDED = Pattern.compile("(?i)\\bexcluded\\.([A-Za-z_][A-Za-z0-9_]*)");
    private static final Pattern CAST_INTEGER = Pattern.compile("(?i)\\bAS\\s+INTEGER\\s*\\)");
    private static final Pattern INSERT = Pattern.compile("(?i)^\\s*INSERT\\s+INTO\\b");

    /** The MySQL form of one SQLite statement. Statements without SQLite-only parts come back unchanged. */
    public static String toMySql(String sql) {
        if (sql == null) {
            return null;
        }
        String s = sql;
        Matcher m = INSERT_OR.matcher(s);
        if (m.find()) {
            s = m.replaceFirst(m.group(1).equalsIgnoreCase("IGNORE") ? "INSERT IGNORE INTO" : "REPLACE INTO");
        }
        Matcher nothing = ON_CONFLICT_NOTHING.matcher(s);
        if (nothing.find()) {
            s = nothing.replaceFirst("");
            s = INSERT.matcher(s).replaceFirst("INSERT IGNORE INTO");
        }
        s = ON_CONFLICT_UPDATE.matcher(s).replaceFirst("ON DUPLICATE KEY UPDATE");
        s = EXCLUDED.matcher(s).replaceAll("VALUES($1)");
        s = twoArgument(s, "MAX", "GREATEST");
        s = twoArgument(s, "MIN", "LEAST");
        s = CAST_INTEGER.matcher(s).replaceAll("AS SIGNED)");
        return s;
    }

    /** MAX(a, b) with two arguments (not the MAX(column) aggregate) becomes GREATEST(a, b). */
    static String twoArgument(String sql, String fn, String replacement) {
        StringBuilder out = new StringBuilder();
        int i = 0;
        Pattern p = Pattern.compile("(?i)\\b" + fn + "\\s*\\(");
        Matcher m = p.matcher(sql);
        while (m.find(i)) {
            if (insideQuotes(sql, m.start())) {
                out.append(sql, i, m.end());
                i = m.end();
                continue;
            }
            int open = m.end() - 1;
            int depth = 0;
            boolean comma = false;
            int close = -1;
            boolean quoted = false;
            for (int j = open; j < sql.length(); j++) {
                char ch = sql.charAt(j);
                if (ch == '\'') {
                    quoted = !quoted;
                } else if (!quoted && ch == '(') {
                    depth++;
                } else if (!quoted && ch == ')') {
                    depth--;
                    if (depth == 0) {
                        close = j;
                        break;
                    }
                } else if (!quoted && ch == ',' && depth == 1) {
                    comma = true;
                }
            }
            out.append(sql, i, m.start());
            if (comma && close > 0) {
                out.append(replacement).append('(');
            } else {
                out.append(sql, m.start(), m.end());
            }
            i = m.end();
        }
        out.append(sql.substring(i));
        return out.toString();
    }

    /** Whether a position is inside a '...' text literal (an odd number of quotes before it). */
    private static boolean insideQuotes(String sql, int at) {
        int quotes = 0;
        for (int k = 0; k < at; k++) {
            if (sql.charAt(k) == '\'') {
                quotes++;
            }
        }
        return quotes % 2 == 1;
    }

    private static final Pattern CREATE_TABLE = Pattern.compile("(?is)^\\s*CREATE\\s+TABLE\\s+(\\w+)\\s*\\((.*)\\)\\s*$");
    private static final Pattern ADD_COLUMN = Pattern.compile("(?is)^\\s*ALTER\\s+TABLE\\s+(\\w+)\\s+ADD\\s+COLUMN\\s+(.*)$");
    private static final Pattern CREATE_INDEX = Pattern.compile("(?is)^\\s*CREATE\\s+(UNIQUE\\s+)?INDEX\\s+(\\w+)\\s+ON\\s+(\\w+)\\s*\\((.*)\\)\\s*$");

    /** Text columns that are keys or indexed: MySQL needs a length for those. */
    static Set<String> keyColumns(List<String[]> migrations) {
        java.util.HashSet<String> out = new java.util.HashSet<>();
        Pattern keyList = Pattern.compile("(?i)(PRIMARY\\s+KEY|UNIQUE)\\s*\\(([^)]*)\\)");
        for (String[] step : migrations) {
            for (String sql : step) {
                Matcher idx = CREATE_INDEX.matcher(sql);
                if (idx.find()) {
                    for (String col : idx.group(4).split(",")) {
                        out.add(idx.group(3).toLowerCase(Locale.ROOT) + "." + col.trim().split("\\s+")[0].toLowerCase(Locale.ROOT));
                    }
                }
                Matcher table = CREATE_TABLE.matcher(sql);
                if (table.find()) {
                    String name = table.group(1).toLowerCase(Locale.ROOT);
                    Matcher keys = keyList.matcher(table.group(2));
                    while (keys.find()) {
                        for (String col : keys.group(2).split(",")) {
                            out.add(name + "." + col.trim().toLowerCase(Locale.ROOT));
                        }
                    }
                    for (String def : columns(table.group(2))) {
                        String[] w = def.trim().split("\\s+");
                        String up = def.toUpperCase(Locale.ROOT);
                        if (w.length > 1 && (up.contains("PRIMARY KEY") || up.contains(" UNIQUE"))) {
                            out.add(name + "." + w[0].toLowerCase(Locale.ROOT));
                        }
                    }
                }
            }
        }
        return out;
    }

    /** The column and constraint definitions of a CREATE TABLE body, split at top-level commas. */
    static List<String> columns(String body) {
        List<String> out = new ArrayList<>();
        int depth = 0;
        int start = 0;
        for (int i = 0; i < body.length(); i++) {
            char ch = body.charAt(i);
            if (ch == '(') {
                depth++;
            } else if (ch == ')') {
                depth--;
            } else if (ch == ',' && depth == 0) {
                out.add(body.substring(start, i));
                start = i + 1;
            }
        }
        out.add(body.substring(start));
        return out;
    }

    /** One schema statement in MySQL's types: INTEGER to BIGINT, REAL to DOUBLE, BLOB to LONGBLOB, TEXT keys to VARCHAR. */
    public static String toMySqlSchema(String sql, Set<String> keyColumns) {
        Matcher table = CREATE_TABLE.matcher(sql);
        if (table.find()) {
            String name = table.group(1);
            List<String> defs = new ArrayList<>();
            for (String def : columns(table.group(2))) {
                defs.add(column(name, def.trim(), keyColumns));
            }
            return "CREATE TABLE " + name + " (" + String.join(", ", defs) + ") DEFAULT CHARSET=utf8mb4";
        }
        Matcher add = ADD_COLUMN.matcher(sql);
        if (add.find()) {
            return "ALTER TABLE " + add.group(1) + " ADD COLUMN " + column(add.group(1), add.group(2).trim(), keyColumns);
        }
        Matcher idx = CREATE_INDEX.matcher(sql);
        if (idx.find()) {
            return sql;
        }
        return sql;
    }

    private static String column(String table, String def, Set<String> keyColumns) {
        String[] w = def.split("\\s+", 3);
        String first = w[0].toUpperCase(Locale.ROOT);
        if (w.length < 2 || first.equals("PRIMARY") || first.equals("UNIQUE") || first.equals("CHECK") || first.equals("FOREIGN")
                || first.equals("CONSTRAINT")) {
            return def;
        }
        String col = w[0];
        String type = w[1].toUpperCase(Locale.ROOT);
        String rest = w.length > 2 ? " " + w[2] : "";
        String restUp = rest.toUpperCase(Locale.ROOT);
        String mysqlType = switch (type) {
            case "INTEGER" -> "BIGINT";
            case "REAL" -> "DOUBLE";
            case "BLOB" -> "LONGBLOB";
            case "TEXT" -> keyColumns.contains(table.toLowerCase(Locale.ROOT) + "." + col.toLowerCase(Locale.ROOT))
                    || restUp.contains("DEFAULT") || restUp.contains("UNIQUE") || restUp.contains("PRIMARY KEY") ? "VARCHAR(191)" : "TEXT";
            default -> w[1];
        };
        if (restUp.contains("AUTOINCREMENT")) {
            // MySQL wants AUTO_INCREMENT before PRIMARY KEY.
            String others = rest.replaceAll("(?i)\\bPRIMARY\\s+KEY\\b", "").replaceAll("(?i)\\bAUTOINCREMENT\\b", "").trim();
            return col + " " + mysqlType + " AUTO_INCREMENT PRIMARY KEY" + (others.isEmpty() ? "" : " " + others);
        }
        return col + " " + mysqlType + rest;
    }

    /**
     * Wraps a MySQL connection so that every statement prepared or run on it is translated with
     * {@link #toMySql} first. An INSERT prepared without asking for its generated keys asks for them
     * anyway (SQLite always has them; MySQL only when asked).
     */
    public static java.sql.Connection translating(java.sql.Connection real) {
        return (java.sql.Connection) java.lang.reflect.Proxy.newProxyInstance(Sql.class.getClassLoader(),
                new Class<?>[]{java.sql.Connection.class}, (proxy, method, args) -> {
                    String name = method.getName();
                    try {
                        if (name.equals("unwrap") && args != null && args[0] instanceof Class<?> c && c.isInstance(real)) {
                            return real;
                        }
                        if ((name.equals("prepareStatement") || name.equals("prepareCall") || name.equals("nativeSQL"))
                                && args != null && args.length > 0 && args[0] instanceof String sql) {
                            String translated = toMySql(sql);
                            if (name.equals("prepareStatement") && args.length == 1 && INSERT_ANY.matcher(translated).find()) {
                                return real.prepareStatement(translated, java.sql.Statement.RETURN_GENERATED_KEYS);
                            }
                            Object[] copy = args.clone();
                            copy[0] = translated;
                            return method.invoke(real, copy);
                        }
                        Object out = method.invoke(real, args);
                        if (name.equals("createStatement") && out instanceof java.sql.Statement st) {
                            return statement(st);
                        }
                        return out;
                    } catch (java.lang.reflect.InvocationTargetException e) {
                        throw e.getCause();
                    }
                });
    }

    private static final Pattern INSERT_ANY = Pattern.compile("(?i)^\\s*(INSERT|REPLACE)\\b");

    private static java.sql.Statement statement(java.sql.Statement real) {
        return (java.sql.Statement) java.lang.reflect.Proxy.newProxyInstance(Sql.class.getClassLoader(),
                new Class<?>[]{java.sql.Statement.class}, (proxy, method, args) -> {
                    try {
                        String name = method.getName();
                        if ((name.startsWith("execute") || name.equals("addBatch")) && args != null && args.length > 0
                                && args[0] instanceof String sql) {
                            Object[] copy = args.clone();
                            copy[0] = toMySql(sql);
                            if (name.equals("executeUpdate") && copy.length == 1 && INSERT_ANY.matcher((String) copy[0]).find()) {
                                return real.executeUpdate((String) copy[0], java.sql.Statement.RETURN_GENERATED_KEYS);
                            }
                            return method.invoke(real, copy);
                        }
                        return method.invoke(real, args);
                    } catch (java.lang.reflect.InvocationTargetException e) {
                        throw e.getCause();
                    }
                });
    }
}
