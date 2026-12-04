package com.shouryuuko.aizo.analysis;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

final class ThreatRules {
    static final List<String> TYPES = List.of("sqli", "traversal", "command", "xss", "scan", "bruteforce", "dos", "automation");

    private static final Pattern SQL_UNION = Pattern.compile("\\bunion\\s+(?:(?:all|distinct)\\s+)?select\\b");
    private static final Pattern SQL_COMPARISON = Pattern.compile(
            "(?:['\"\u0060]|\\d)\\s*\\)?\\s+\\b(?:or|and)\\s+['\"\u0060]?[\\w.-]{1,100}['\"\u0060]?\\s*(?:=|<>|!=)\\s*['\"\u0060]?[\\w.-]{1,100}");
    private static final Pattern SQL_FUNCTION = Pattern.compile(
            "\\b(?:pg_sleep|benchmark|extractvalue|updatexml)\\s*\\(|\\bwaitfor\\s+delay\\b");
    private static final Pattern SQL_STATEMENT = Pattern.compile(
            ";\\s*(?:select\\s+|drop\\s+(?:table|database)\\b|insert\\s+into\\b|delete\\s+from\\b|update\\s+[\\w.]{1,128}\\s+set\\b)");
    private static final Pattern TRAVERSAL = Pattern.compile("(?:^|[/\\\\?=&#])\\.\\.(?:[/\\\\]|$)");
    private static final String SHELL_WORD =
            "(?:(?:[/\\\\][\\w.-]{1,64}){1,8}[/\\\\])?"
                    + "(?:bash|dash|sh|zsh|ksh|cmd(?:\\.exe)?|powershell(?:\\.exe)?|pwsh|"
                    + "curl|wget|whoami|id|uname|cat|ping|nslookup|python[23]?|perl|base64)";
    private static final Pattern COMMAND = Pattern.compile(
            "(?:(?:[;|\\r\\n]|&&|\\$\\(|\\u0060)\\s*" + SHELL_WORD + ")(?=[\\s;|&)\\u0060]|$)");
    private static final Pattern XSS = Pattern.compile(
            "<\\s*(?:script|iframe|object|embed)\\b|<[^<>]{0,300}\\s+on[a-z]{2,30}\\s*=|[='\"(\\s](?:javascript\\s*:|data\\s*:\\s*text/html)");
    private static final Pattern SENSITIVE_RESOURCE = Pattern.compile(
            "(?:^|/)(?:\\.(?:git|svn|hg)(?:/|$)|\\.env(?:[./-][a-z0-9._/-]{0,80}|$)|"
                    + "\\.htpasswd(?:/|$)|wp-config\\.php(?:[./]|$)|vendor/phpunit(?:/|$)|"
                    + "server-status(?:/|$)|actuator/(?:env|heapdump)(?:/|$))");
    private static final Pattern PROBE_RESOURCE = Pattern.compile(
            "(?:^|/)(?:wp-login\\.php|wp-admin|xmlrpc\\.php|phpmyadmin|jmx-console|web-console)(?:/|$)");

    private ThreatRules() { }

    static String normalize(String target) {
        int query = target.indexOf('?');
        if (query >= 0 && target.indexOf('+', query + 1) >= 0) {
            target = target.substring(0, query + 1) + target.substring(query + 1).replace('+', ' ');
        }
        for (int pass = 0; pass < 2; pass++) {
            if (target.indexOf('%') < 0 && target.indexOf('\\') < 0) break;
            String decoded = decodeAscii(target);
            if (target.equals(decoded)) break;
            target = decoded;
        }
        return target.toLowerCase(Locale.ROOT);
    }

    static List<LogReport.Threat> signatures(String target, String path, int status) {
        var matches = new ArrayList<LogReport.Threat>(0);
        if (target.indexOf(' ') >= 0 || target.indexOf(';') >= 0 || target.indexOf('(') >= 0 || target.contains("/*")) {
            String sql = withoutSqlComments(target);
            if (SQL_UNION.matcher(sql).find()) {
                matches.add(new LogReport.Threat("sqli", "SQL-конструкция объединения результатов"));
            } else if (SQL_COMPARISON.matcher(sql).find()) {
                matches.add(new LogReport.Threat("sqli", "SQL-подобное условие сравнения"));
            } else if (SQL_FUNCTION.matcher(sql).find()) {
                matches.add(new LogReport.Threat("sqli", "Характерная функция или оператор задержки SQL"));
            } else if (SQL_STATEMENT.matcher(sql).find()) {
                matches.add(new LogReport.Threat("sqli", "Дополнительная SQL-команда в параметре запроса"));
            }
        }
        if (target.contains("..") && TRAVERSAL.matcher(target).find()) {
            matches.add(new LogReport.Threat("traversal", "Переход в родительский каталог в адресе запроса"));
        }
        if ((target.indexOf(';') >= 0 || target.indexOf('|') >= 0 || target.indexOf('&') >= 0 || target.indexOf('$') >= 0
                || target.indexOf('\u0060') >= 0 || target.indexOf('\n') >= 0 || target.indexOf('\r') >= 0)
                && COMMAND.matcher(target).find()) {
            matches.add(new LogReport.Threat("command", "Управляющий символ оболочки перед именем команды"));
        }
        if ((target.indexOf('<') >= 0 || target.contains("&lt;") || target.contains("&#")
                || target.contains("javascript:") || target.contains("data:"))
                && XSS.matcher(decodeHtmlBrackets(target)).find()) {
            matches.add(new LogReport.Threat("xss", "Активная HTML-разметка или сценарий в адресе запроса"));
        }
        if (path != null && (SENSITIVE_RESOURCE.matcher(path).find()
                || ((status == 404 || status == 410) && PROBE_RESOURCE.matcher(path).find()))) {
            matches.add(new LogReport.Threat("scan", "Запрос к служебному ресурсу, часто проверяемому при сканировании"));
        }
        return matches;
    }

    private static String withoutSqlComments(String value) {
        int start = value.indexOf("/*");
        if (start < 0) return value;
        var result = new StringBuilder(value.length());
        int offset = 0;
        while (start >= 0) {
            int end = value.indexOf("*/", start + 2);
            if (end < 0) break;
            result.append(value, offset, start).append(' ');
            offset = end + 2;
            start = value.indexOf("/*", offset);
        }
        return result.append(value, offset, value.length()).toString();
    }

    private static String decodeAscii(String value) {
        var decoded = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char current = value.charAt(i);
            int prefix = current == '%' ? 1 : 0;
            if (current == '\\' && i + 1 < value.length() && value.charAt(i + 1) == 'x') prefix = 2;
            if (prefix != 0 && i + prefix + 1 < value.length()) {
                int upper = Character.digit(value.charAt(i + prefix), 16);
                int lower = Character.digit(value.charAt(i + prefix + 1), 16);
                if (upper >= 0 && upper <= 7 && lower >= 0) {
                    decoded.append((char) (upper * 16 + lower));
                    i += prefix + 1;
                    continue;
                }
            }
            decoded.append(current);
        }
        return decoded.toString();
    }

    private static String decodeHtmlBrackets(String target) {
        if (target.indexOf('&') < 0) return target;
        return target.replace("&lt;", "<").replace("&#60;", "<").replace("&#x3c;", "<")
                .replace("&gt;", ">").replace("&#62;", ">").replace("&#x3e;", ">");
    }
}
