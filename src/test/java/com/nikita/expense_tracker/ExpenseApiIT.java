package com.nikita.expense_tracker;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import javax.sql.DataSource;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.IntFunction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Integration tests: the REAL application (security filters, JWT, Hibernate, Flyway migrations)
 * talking to a REAL MySQL 8.4 that Testcontainers starts in Docker, called over real HTTP.
 * Runs with "mvnw verify" (needs Docker). "mvnw test" runs only the fast unit tests.
 */
@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ExpenseApiIT {

    private static final String PASSWORD = "correct-horse-1";

    @Container
    static MySQLContainer mysql = new MySQLContainer("mysql:8.4")
            .withDatabaseName("expense_it")
            .withUsername("app")
            .withPassword("app-secret");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> {
            String url = mysql.getJdbcUrl();
            return url + (url.contains("?") ? "&" : "?") + "allowPublicKeyRetrieval=true&useSSL=false";
        });
        registry.add("spring.datasource.username", mysql::getUsername);
        registry.add("spring.datasource.password", mysql::getPassword);
        registry.add("app.jwt.secret", () -> "integration-test-secret-0123456789abcdef-xyz");
        registry.add("gemini.api.key", () -> "");   // never call the real AI from a test
    }

    @Value("${local.server.port}")
    private int port;

    @Autowired
    private DataSource dataSource;

    private JdbcTemplate jdbc;
    private final HttpClient http = HttpClient.newHttpClient();

    @BeforeEach
    void setUp() {
        jdbc = new JdbcTemplate(dataSource);
    }

    // ================= authentication =================

    @Test
    void withoutAValidToken_everyExpenseEndpointAnswers401() {
        assertThat(call("GET", "/api/expenses", null, null, null).status()).isEqualTo(401);
        assertThat(call("GET", "/api/expenses", "abc", null, null).status()).isEqualTo(401);
        assertThat(call("POST", "/api/expenses", null, null,
                "{\"title\":\"x\",\"amount\":1}").status()).isEqualTo(401);
        assertThat(call("GET", "/api/expenses/total", "not.a.jwt", null, null).status()).isEqualTo(401);
        assertThat(call("POST", "/api/ai/ask", null, null, "{\"question\":\"hi\"}").status()).isEqualTo(401);
        assertThat(call("GET", "/api/ai/anomalies", null, null, null).status()).isEqualTo(401);
    }

    @Test
    void registerThenLogin_works_andDuplicateEmailsAreRefusedIgnoringCase() {
        String email = uniqueEmail();
        Response registered = register(email, PASSWORD);
        assertThat(registered.status()).isEqualTo(201);

        Response login = login(email, PASSWORD);
        assertThat(login.status()).isEqualTo(200);
        assertThat(string(login.body(), "token")).isNotBlank();

        assertThat(register(email.toUpperCase(), PASSWORD).status()).isEqualTo(409);
        assertThat(login(email, "wrong-password-1").status()).isEqualTo(401);
    }

    @Test
    void afterFiveWrongPasswords_evenTheCorrectPasswordIsTemporarilyRefused() {
        String email = uniqueEmail();
        register(email, PASSWORD);

        for (int i = 0; i < 5; i++) {
            assertThat(login(email, "wrong-password-1").status()).isEqualTo(401);
        }
        assertThat(login(email, PASSWORD).status()).isEqualTo(429);
    }

    // ================= per-user isolation =================

    @Test
    void aUserCanNeverReadChangeOrDeleteAnotherUsersExpense() {
        String alice = newUserToken();
        String bob = newUserToken();
        long id = number(createExpense(alice, null, "Groceries", "450", "Food").body(), "id");

        assertThat(call("GET", "/api/expenses/" + id, bob, null, null).status()).isEqualTo(404);
        assertThat(call("PUT", "/api/expenses/" + id, bob, null,
                "{\"title\":\"hacked\",\"amount\":1,\"version\":0}").status()).isEqualTo(404);
        assertThat(call("DELETE", "/api/expenses/" + id, bob, null, null).status()).isEqualTo(404);

        // Bob sees nothing of Alice's data anywhere
        assertThat(number(call("GET", "/api/expenses", bob, null, null).body(), "totalElements")).isZero();
        assertThat(call("GET", "/api/expenses/total", bob, null, null).body()).contains("\"total\":0.00");

        // ...and Alice's expense is untouched
        Response stillThere = call("GET", "/api/expenses/" + id, alice, null, null);
        assertThat(stillThere.status()).isEqualTo(200);
        assertThat(stillThere.body()).contains("Groceries").contains("\"version\":0");
    }

    // ================= idempotency =================

    @Test
    void retryingWithTheSameIdempotencyKey_createsOnlyOneExpense() {
        String alice = newUserToken();

        Response first = createExpense(alice, "retry-key-0001", "Groceries", "450", "Food");
        Response retry = createExpense(alice, "retry-key-0001", "Groceries", "450", "Food");

        assertThat(first.status()).isEqualTo(201);
        assertThat(retry.status()).isEqualTo(200);
        assertThat(retry.header("Idempotent-Replayed")).isEqualTo("true");
        assertThat(number(retry.body(), "id")).isEqualTo(number(first.body(), "id"));
        assertThat(number(call("GET", "/api/expenses", alice, null, null).body(), "totalElements")).isEqualTo(1);
    }

    @Test
    void reusingAKeyForADifferentExpense_isAConflict() {
        String alice = newUserToken();
        createExpense(alice, "retry-key-0002", "Groceries", "450", "Food");

        assertThat(createExpense(alice, "retry-key-0002", "Something else", "999", "Food").status()).isEqualTo(409);
    }

    @Test
    void sameKeyUsedByTwoUsers_isIndependent() {
        String alice = newUserToken();
        String bob = newUserToken();

        assertThat(createExpense(alice, "shared-key-001", "A", "1", "Food").status()).isEqualTo(201);
        assertThat(createExpense(bob, "shared-key-001", "B", "2", "Food").status()).isEqualTo(201);
    }

    @Test
    void tenIdenticalRequestsAtTheSameInstant_createExactlyOneExpense() throws Exception {
        String alice = newUserToken();

        List<Response> responses = fireConcurrently(10,
                i -> createExpense(alice, "race-key-00001", "Groceries", "450", "Food"));

        long created = responses.stream().filter(r -> r.status() == 201).count();
        long replayed = responses.stream().filter(r -> r.status() == 200).count();
        assertThat(created).as("responses: %s", statuses(responses)).isEqualTo(1);
        assertThat(replayed).as("responses: %s", statuses(responses)).isEqualTo(9);
        assertThat(number(call("GET", "/api/expenses", alice, null, null).body(), "totalElements")).isEqualTo(1);
    }

    // ================= optimistic locking =================

    @Test
    void updatingWithAStaleVersion_isRefusedWith409() {
        String alice = newUserToken();
        long id = number(createExpense(alice, null, "Lunch", "100", "Food").body(), "id");

        Response ok = call("PUT", "/api/expenses/" + id, alice, null,
                "{\"title\":\"Lunch\",\"amount\":150,\"category\":\"Food\",\"version\":0}");
        assertThat(ok.status()).isEqualTo(200);
        assertThat(ok.body()).contains("\"version\":1");

        Response stale = call("PUT", "/api/expenses/" + id, alice, null,
                "{\"title\":\"Lunch\",\"amount\":999,\"category\":\"Food\",\"version\":0}");
        assertThat(stale.status()).isEqualTo(409);
    }

    @Test
    void eightSimultaneousEditsOfTheSameVersion_exactlyOneWins() throws Exception {
        String alice = newUserToken();
        long id = number(createExpense(alice, null, "Lunch", "100", "Food").body(), "id");

        List<Response> responses = fireConcurrently(8, i -> call("PUT", "/api/expenses/" + id, alice, null,
                "{\"title\":\"writer-" + i + "\",\"amount\":" + (200 + i) + ",\"category\":\"Food\",\"version\":0}"));

        long won = responses.stream().filter(r -> r.status() == 200).count();
        long refused = responses.stream().filter(r -> r.status() == 409).count();
        assertThat(won).as("responses: %s", statuses(responses)).isEqualTo(1);
        assertThat(refused).as("responses: %s", statuses(responses)).isEqualTo(7);
        assertThat(call("GET", "/api/expenses/" + id, alice, null, null).body()).contains("\"version\":1");
    }

    // ================= SQL aggregation, filtering, AI =================

    @Test
    void totalsAndCategorySummariesAreComputedByMySql() {
        String alice = newUserToken();
        createExpense(alice, null, "A", "100.50", "Food");
        createExpense(alice, null, "B", "50.25", "Food");
        createExpense(alice, null, "C", "20", "Travel");

        assertThat(call("GET", "/api/expenses/total", alice, null, null).body()).contains("\"total\":170.75");
        assertThat(call("GET", "/api/expenses/summary/categories", alice, null, null).body())
                .contains("\"category\":\"Food\",\"total\":150.75,\"count\":2")
                .contains("\"category\":\"Travel\",\"total\":20.00,\"count\":1");
    }

    @Test
    void categoryFilterIgnoresCase_becauseOfTheDatabaseCollation() {
        String alice = newUserToken();
        createExpense(alice, null, "Dinner", "300", "Food");

        Response page = call("GET", "/api/expenses?category=fOOd", alice, null, null);

        assertThat(number(page.body(), "totalElements")).isEqualTo(1);
    }

    @Test
    void askingTheAiWithoutAConfiguredKey_failsCleanlyWith503() {
        String alice = newUserToken();

        Response response = call("POST", "/api/ai/ask", alice, null, "{\"question\":\"Where did I spend most?\"}");

        assertThat(response.status()).isEqualTo(503);
        assertThat(response.body()).contains("not configured");
    }

    @Test
    void parsingExpenseTextWithoutAKey_is503_andBlankTextIs400() {
        String alice = newUserToken();

        assertThat(call("POST", "/api/ai/parse-expense", alice, null,
                "{\"text\":\"paid 450 for groceries yesterday\"}").status()).isEqualTo(503);
        assertThat(call("POST", "/api/ai/parse-expense", alice, null, "{\"text\":\"\"}").status()).isEqualTo(400);
    }

    @Test
    void anomaliesAreFoundBySql_andStillReturnedWhenTheAiIsUnavailable() {
        String alice = newUserToken();
        long userId = userIdOf(alice);
        java.time.LocalDate today = java.time.LocalDate.now(java.time.ZoneOffset.UTC);

        for (int monthsBack = 1; monthsBack <= 4; monthsBack++) {
            insertExpense(userId, "Usual food", "400.00", "Food", today.withDayOfMonth(10).minusMonths(monthsBack));
        }
        insertExpense(userId, "Big food month", "900.00", "Food", today.withDayOfMonth(1));

        Response response = call("GET", "/api/ai/anomalies", alice, null, null);

        assertThat(response.status()).isEqualTo(200);
        assertThat(response.body())
                .contains("\"category\":\"Food\"")
                .contains("\"thisMonth\":900.00")
                .contains("\"usualMonthly\":400.00")
                .contains("\"percentAbove\":125")
                .contains("\"explanation\":null");   // no AI key in tests: findings still come back
    }

    // ================= index proof =================

    @Test
    void listQueriesUseTheCompositeIndexes_explainProof() {
        String bulkToken = newUserToken();
        String targetToken = newUserToken();
        long bulkUser = userIdOf(bulkToken);
        long targetUser = userIdOf(targetToken);

        // A busy table: 200 rows for the target user, 20,000 for somebody else.
        bulkInsert(targetUser, 200);
        bulkInsert(bulkUser, 10_000);
        bulkInsert(bulkUser, 10_000);
        jdbc.queryForList("ANALYZE TABLE expenses");

        String listQuery = "SELECT id FROM expenses %s WHERE user_id = " + targetUser
                + " ORDER BY `date` DESC, id DESC LIMIT 20";
        String categoryQuery = "SELECT id FROM expenses WHERE user_id = " + targetUser
                + " AND category = 'Food' ORDER BY `date` DESC, id DESC LIMIT 20";

        Map<String, Object> withIndexes = explain(listQuery.formatted(""));
        Map<String, Object> scanEverything = explain(listQuery.formatted("FORCE INDEX (PRIMARY)"));
        Map<String, Object> category = explain(categoryQuery);

        assertThat((String) withIndexes.get("key")).startsWith("idx_expenses_user");
        assertThat(rows(withIndexes) * 5).isLessThan(rows(scanEverything));
        assertThat((String) category.get("key")).isEqualTo("idx_expenses_user_category_date");
        assertThat(rows(category)).isLessThan(500);
    }

    // ================= helpers =================

    private record Response(int status, String body, HttpHeaders headers) {
        String header(String name) {
            return headers.firstValue(name).orElse(null);
        }
    }

    private Response call(String method, String path, String token, String idempotencyKey, String json) {
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
            if (token != null) {
                builder.header("Authorization", "Bearer " + token);
            }
            if (idempotencyKey != null) {
                builder.header("Idempotency-Key", idempotencyKey);
            }
            if (json != null) {
                builder.header("Content-Type", "application/json");
                builder.method(method, BodyPublishers.ofString(json));
            } else {
                builder.method(method, BodyPublishers.noBody());
            }
            HttpResponse<String> response = http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
            return new Response(response.statusCode(), response.body(), response.headers());
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private Response register(String email, String password) {
        return call("POST", "/api/auth/register", null, null,
                "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}");
    }

    private Response login(String email, String password) {
        return call("POST", "/api/auth/login", null, null,
                "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}");
    }

    private String newUserToken() {
        Response response = register(uniqueEmail(), PASSWORD);
        assertThat(response.status()).isEqualTo(201);
        return string(response.body(), "token");
    }

    private Response createExpense(String token, String idempotencyKey, String title, String amount, String category) {
        return call("POST", "/api/expenses", token, idempotencyKey,
                "{\"title\":\"" + title + "\",\"amount\":" + amount + ",\"category\":\"" + category + "\"}");
    }

    private static String uniqueEmail() {
        return "user-" + UUID.randomUUID() + "@example.com";
    }

    // The JWT payload is base64url JSON; "sub" is the user id.
    private static long userIdOf(String token) {
        String payload = new String(Base64.getUrlDecoder().decode(token.split("\\.")[1]), StandardCharsets.UTF_8);
        return number(payload.replace("\"sub\":\"", "\"sub\":"), "sub");
    }

    private static String string(String json, String field) {
        Matcher m = Pattern.compile("\"" + field + "\":\"([^\"]*)\"").matcher(json);
        assertThat(m.find()).as("field '%s' in %s", field, json).isTrue();
        return m.group(1);
    }

    private static long number(String json, String field) {
        Matcher m = Pattern.compile("\"" + field + "\":\"?(\\d+)").matcher(json);
        assertThat(m.find()).as("field '%s' in %s", field, json).isTrue();
        return Long.parseLong(m.group(1));
    }

    private static List<Integer> statuses(List<Response> responses) {
        return responses.stream().map(Response::status).toList();
    }

    /** Starts n threads that all fire at the same moment, and returns every response. */
    private List<Response> fireConcurrently(int n, IntFunction<Response> call) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(n);
        try {
            CountDownLatch ready = new CountDownLatch(n);
            CountDownLatch go = new CountDownLatch(1);
            List<Future<Response>> futures = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                final int index = i;
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    return call.apply(index);
                }));
            }
            ready.await();
            go.countDown();
            List<Response> results = new ArrayList<>();
            for (Future<Response> f : futures) {
                results.add(f.get(60, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    private void insertExpense(long userId, String title, String amount, String category, java.time.LocalDate date) {
        jdbc.update("INSERT INTO expenses (user_id, title, amount, category, `date`, version) VALUES (?, ?, ?, ?, ?, 0)",
                userId, title, new java.math.BigDecimal(amount), category, java.sql.Date.valueOf(date));
    }

    private void bulkInsert(long userId, int rows) {
        String digits = "(SELECT 0 AS n UNION ALL SELECT 1 UNION ALL SELECT 2 UNION ALL SELECT 3 UNION ALL SELECT 4"
                + " UNION ALL SELECT 5 UNION ALL SELECT 6 UNION ALL SELECT 7 UNION ALL SELECT 8 UNION ALL SELECT 9)";
        String sql = "INSERT INTO expenses (user_id, title, amount, category, `date`, version) "
                + "SELECT ?, CONCAT('Bulk ', t.n), 10.00, "
                + "ELT(1 + MOD(t.n, 5), 'Food', 'Travel', 'Bills', 'Fun', 'Health'), "
                + "DATE_ADD('2026-01-01', INTERVAL MOD(t.n, 300) DAY), 0 "
                + "FROM (SELECT a.n + 10 * b.n + 100 * c.n + 1000 * d.n AS n FROM "
                + digits + " a, " + digits + " b, " + digits + " c, " + digits + " d) t WHERE t.n < ?";
        jdbc.update(sql, userId, rows);
    }

    private Map<String, Object> explain(String sql) {
        List<Map<String, Object>> plan = jdbc.queryForList("EXPLAIN " + sql);
        System.out.println("\n===== EXPLAIN " + sql + "\n" + plan.get(0) + "\n");
        return plan.get(0);
    }

    private static long rows(Map<String, Object> plan) {
        return ((Number) plan.get("rows")).longValue();
    }
}
