package dev.onehub.connectors.gmail;

import com.google.api.client.http.LowLevelHttpRequest;
import com.google.api.client.http.LowLevelHttpResponse;
import com.google.api.client.json.gson.GsonFactory;
import com.google.api.client.testing.http.MockHttpTransport;
import com.google.api.client.testing.http.MockLowLevelHttpRequest;
import com.google.api.client.testing.http.MockLowLevelHttpResponse;
import com.google.api.services.gmail.Gmail;
import dev.onehub.connectors.gmail.GmailAccounts.Account;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A pretend Gmail API for tests: answers HTTP calls from canned JSON keyed by
 * "METHOD path-fragment" and records every call made, so tests can check what the
 * hub asked Google to do (e.g. that trashing never sends a DELETE).
 */
final class FakeGmail {

    final List<String> calls = new ArrayList<>();
    /** Request bodies, in the same order as {@link #calls} ("" when none). */
    final List<String> bodies = new ArrayList<>();
    private final Map<String, String> routes = new LinkedHashMap<>();

    /** Answer requests whose "METHOD url" contains {@code match} with {@code json}. */
    FakeGmail on(String match, String json) {
        routes.put(match, json);
        return this;
    }

    Gmail client() {
        MockHttpTransport transport = new MockHttpTransport() {
            @Override
            public LowLevelHttpRequest buildRequest(String method, String url) {
                return new MockLowLevelHttpRequest(url) {
                    @Override
                    public LowLevelHttpResponse execute() {
                        String call = method + " " + url;
                        calls.add(call);
                        try {
                            bodies.add(getContentAsString());
                        } catch (java.io.IOException e) {
                            bodies.add("");
                        }
                        for (var r : routes.entrySet()) {
                            if (call.contains(r.getKey())) {
                                return new MockLowLevelHttpResponse().setContentType("application/json")
                                        .setContent(r.getValue());
                            }
                        }
                        return new MockLowLevelHttpResponse().setStatusCode(404).setContentType("application/json")
                                .setContent("{\"error\":{\"code\":404,\"message\":\"Not Found\"}}");
                    }
                };
            }
        };
        return new Gmail.Builder(transport, GsonFactory.getDefaultInstance(), null).setApplicationName("test").build();
    }

    /** Accounts backed by fake Gmail clients instead of real Google tokens. */
    static GmailAccounts accounts(Map<Account, FakeGmail> fakes) {
        Map<String, Gmail> clients = new LinkedHashMap<>();
        fakes.forEach((a, f) -> clients.put(a.key(), f.client()));
        return new GmailAccounts(List.of(), new GmailTags(null), null) {
            @Override
            public List<Account> all() {
                return List.copyOf(fakes.keySet());
            }

            @Override
            public Gmail gmail(Account a) {
                return clients.get(a.key());
            }
        };
    }
}
