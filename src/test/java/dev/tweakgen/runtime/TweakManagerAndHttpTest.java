package dev.tweakgen.runtime;

import com.google.gson.Gson;
import dev.tweakgen.http.LogBufferHandler;
import dev.tweakgen.http.TweakHttpServer;
import dev.tweakgen.request.RequestManager;
import dev.tweakgen.request.RequestStatus;
import dev.tweakgen.request.TweakMode;
import dev.tweakgen.request.TweakRequest;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Proxy;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class TweakManagerAndHttpTest {

    private static final Gson GSON = new Gson();

    @TempDir
    Path tempDir;

    private Plugin dummyPlugin() {
        return (Plugin) Proxy.newProxyInstance(
                Plugin.class.getClassLoader(),
                new Class<?>[]{Plugin.class},
                (proxy, method, args) -> {
                    if ("getName".equals(method.getName())) return "TweakGenTest";
                    return null;
                }
        );
    }

    @Test
    void compileHotLoadReloadRollbackAndHttpApi() throws Exception {
        Logger logger = Logger.getLogger("TweakManagerAndHttpTest");
        LogBufferHandler logBuffer = new LogBufferHandler(50);
        logger.addHandler(logBuffer);

        TweakCompiler compiler = new TweakCompiler(List.of());
        TweakManager tweakManager = new TweakManager(
                dummyPlugin(),
                logger,
                tempDir.resolve("tweaks"),
                compiler,
                Callable::call,
                10
        );
        RequestManager requestManager = new RequestManager(
                tempDir.resolve("requests.json"),
                logger,
                TweakMode.AI_DECIDES,
                0
        );

        TweakHttpServer http = new TweakHttpServer(
                "127.0.0.1",
                0,
                "secret-token",
                false,
                tweakManager,
                requestManager,
                logBuffer,
                new TweakHttpServer.ServerBridge() {
                    @Override
                    public Map<String, Object> getServerInfo() {
                        return Map.of("minecraftVersion", "1.21.4");
                    }

                    @Override
                    public void notifyPlayer(String playerUuid, String message) {
                    }
                },
                logger
        );

        http.start();
        try {
            String baseUrl = "http://127.0.0.1:" + http.getBoundPort();
            HttpClient client = HttpClient.newHttpClient();

            // 1. Auth check
            HttpResponse<String> unauth = client.send(
                    HttpRequest.newBuilder(URI.create(baseUrl + "/api/health")).GET().build(),
                    HttpResponse.BodyHandlers.ofString()
            );
            assertEquals(401, unauth.statusCode());

            // 2. Health check
            HttpResponse<String> health = client.send(
                    HttpRequest.newBuilder(URI.create(baseUrl + "/api/health"))
                            .header("Authorization", "Bearer secret-token")
                            .GET().build(),
                    HttpResponse.BodyHandlers.ofString()
            );
            assertEquals(200, health.statusCode());
            assertTrue(health.body().contains("AI_DECIDES"));

            // 3. Submit request & claim via HTTP
            TweakRequest req = requestManager.createRequest("Alex", "uuid-alex", false, "Log hello");
            HttpResponse<String> nextResp = client.send(
                    HttpRequest.newBuilder(URI.create(baseUrl + "/api/requests/next?wait=1"))
                            .header("Authorization", "Bearer secret-token")
                            .GET().build(),
                    HttpResponse.BodyHandlers.ofString()
            );
            assertEquals(200, nextResp.statusCode());
            assertTrue(nextResp.body().contains(req.getId()));

            // 4. Submit v1 tweak via HTTP
            String v1Code = """
                    package dev.tweakgen.tweaks;
                    import dev.tweakgen.api.BaseTweak;
                    public class HelloTweak extends BaseTweak {
                        @Override
                        protected void onEnable() {
                            log("Hello v1!");
                        }
                    }
                    """;
            String v1Json = GSON.toJson(Map.of(
                    "id", "hello-tweak",
                    "requestId", req.getId(),
                    "name", "Hello Tweak",
                    "description", "Logs a greeting",
                    "mainClass", "dev.tweakgen.tweaks.HelloTweak",
                    "author", "AI",
                    "files", Map.of("dev/tweakgen/tweaks/HelloTweak.java", v1Code)
            ));
            HttpResponse<String> postV1 = client.send(
                    HttpRequest.newBuilder(URI.create(baseUrl + "/api/tweaks"))
                            .header("Authorization", "Bearer secret-token")
                            .header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofString(v1Json))
                            .build(),
                    HttpResponse.BodyHandlers.ofString()
            );
            assertEquals(200, postV1.statusCode(), postV1.body());
            assertTrue(postV1.body().contains("LOADED"));
            assertTrue(tweakManager.isLoaded("hello-tweak"));
            assertEquals(RequestStatus.COMPLETED, requestManager.getRequest(req.getId()).orElseThrow().getStatus());

            // 5. Submit v2 tweak via HTTP
            String v2Code = v1Code.replace("Hello v1!", "Hello v2!");
            String v2Json = GSON.toJson(Map.of(
                    "id", "hello-tweak",
                    "mainClass", "dev.tweakgen.tweaks.HelloTweak",
                    "files", Map.of("dev/tweakgen/tweaks/HelloTweak.java", v2Code)
            ));
            HttpResponse<String> postV2 = client.send(
                    HttpRequest.newBuilder(URI.create(baseUrl + "/api/tweaks"))
                            .header("Authorization", "Bearer secret-token")
                            .header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofString(v2Json))
                            .build(),
                    HttpResponse.BodyHandlers.ofString()
            );
            assertEquals(200, postV2.statusCode(), postV2.body());
            assertEquals(2, tweakManager.getMeta("hello-tweak").getActiveVersion());

            // 6. Rollback v2 -> v1 via HTTP
            HttpResponse<String> rollbackResp = client.send(
                    HttpRequest.newBuilder(URI.create(baseUrl + "/api/tweaks/hello-tweak/rollback"))
                            .header("Authorization", "Bearer secret-token")
                            .POST(HttpRequest.BodyPublishers.noBody())
                            .build(),
                    HttpResponse.BodyHandlers.ofString()
            );
            assertEquals(200, rollbackResp.statusCode(), rollbackResp.body());
            assertEquals(1, tweakManager.getMeta("hello-tweak").getActiveVersion());

            // 7. Compile error returns 422 with diagnostics
            String badJson = GSON.toJson(Map.of(
                    "id", "bad-tweak",
                    "mainClass", "dev.tweakgen.tweaks.BadTweak",
                    "files", Map.of("dev/tweakgen/tweaks/BadTweak.java", "package dev.tweakgen.tweaks; class BadTweak { broken }")
            ));
            HttpResponse<String> badResp = client.send(
                    HttpRequest.newBuilder(URI.create(baseUrl + "/api/tweaks"))
                            .header("Authorization", "Bearer secret-token")
                            .header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofString(badJson))
                            .build(),
                    HttpResponse.BodyHandlers.ofString()
            );
            assertEquals(422, badResp.statusCode());
            assertTrue(badResp.body().contains("COMPILE_ERROR"));

            tweakManager.unloadAll();
        } finally {
            http.stop();
        }
    }
}
