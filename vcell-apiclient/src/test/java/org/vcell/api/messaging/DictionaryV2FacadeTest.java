package org.vcell.api.messaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.client.VCellApiClient;
import org.vcell.api.dto.dictionary.DictionaryCompound;
import org.vcell.api.dto.dictionary.DictionaryCompounds;
import org.vcell.api.dto.dictionary.DictionaryEnzymes;
import org.vcell.api.dto.dictionary.DictionaryProteins;
import org.vcell.api.dto.dictionary.ModelReactions;
import org.vcell.api.dto.dictionary.ReactionSource;
import org.vcell.api.dto.dictionary.ReactionSources;
import org.vcell.api.dto.dictionary.SpeciesNameMatches;
import org.vcell.api.mapping.dictionary.ReactionSearchMapper.ReactionSearch;
import org.vcell.restclient.ApiException;
import org.vcell.util.DataAccessException;
import org.vcell.util.ObjectNotFoundException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.UserLoginInfo;

import cbit.rmi.event.MessageEvent;
import cbit.vcell.message.server.bootstrap.client.RpcSender;
import cbit.vcell.model.DBFormalSpecies;
import cbit.vcell.model.FormalSpeciesType;
import cbit.vcell.model.ReactionDescription;
import cbit.vcell.model.ReactionQuerySpec;
import cbit.vcell.resource.ClientIdentification;
import cbit.vcell.model.ReactionStepInfo;

/**
 * The dictionary's switch (docs/api-v2-database-families-design.md §2.9; plan §5.1.1 G10): off, every call goes to
 * RPC and none to v2; on, every call goes to v2 and none to RPC, and returns what RPC returned. The first half uses a
 * fake client; the second drives {@link LocalUserMetaDbServerMessaging} against a stub HTTP server and a stub RPC
 * sender, so the wiring and the raw VCML read are covered too.
 */
@Tag("Fast")
public class DictionaryV2FacadeTest {

    // ------------------------------------------------------------------ the facade, with fakes

    private final List<String> rpcCalls = new ArrayList<>();
    private final List<String> v2Calls = new ArrayList<>();

    private final DictionaryV2Facade.Legacy rpc = new DictionaryV2Facade.Legacy() {
        @Override
        public DBFormalSpecies[] getDatabaseSpecies(String likeString, boolean isBound, FormalSpeciesType type,
                                                    int restrictSearch, int rowLimit, boolean bOnlyUser) {
            rpcCalls.add("getDatabaseSpecies");
            return null;
        }

        @Override
        public ReactionDescription[] getUserReactionDescriptions(ReactionQuerySpec spec) {
            rpcCalls.add("getUserReactionDescriptions");
            return null;
        }

        @Override
        public ReactionStepInfo[] getReactionStepInfos(KeyValue[] keys) {
            rpcCalls.add("getReactionStepInfos");
            return null;
        }

        @Override
        public String getReactionStepAsModel(KeyValue key) {
            rpcCalls.add("getReactionStepAsModel");
            return "<rpc/>";
        }
    };

    /** Records each call as "method args"; answers with one item where it can. */
    private final DictionaryClient v2 = new DictionaryClient() {
        @Override
        public DictionaryCompounds listCompounds(String pattern, List<String> fields, String scope, int limit) {
            v2Calls.add("compounds " + pattern + " " + fields + " " + scope + " " + limit);
            return new DictionaryCompounds(List.of(new DictionaryCompound("11", "C00002", List.of("ATP"), "C10H16N5O13P3",
                    null, scope.equals("all") ? null : "21")), false);
        }

        @Override
        public DictionaryEnzymes listEnzymes(String pattern, List<String> fields, String scope, int limit) {
            v2Calls.add("enzymes " + pattern + " " + fields + " " + scope + " " + limit);
            return new DictionaryEnzymes(List.of(), false);
        }

        @Override
        public DictionaryProteins listProteins(String pattern, List<String> fields, String scope, int limit) {
            v2Calls.add("proteins " + pattern + " " + fields + " " + scope + " " + limit);
            return new DictionaryProteins(List.of(), false);
        }

        @Override
        public SpeciesNameMatches listSpeciesNameMatches(List<String> names, int limit) {
            v2Calls.add("matches " + names + " " + limit);
            return new SpeciesNameMatches(List.of("301", "300"), false);
        }

        @Override
        public ModelReactions listModelReactions(ReactionSearch search, int limit) {
            v2Calls.add("reactions " + search + " " + limit);
            return new ModelReactions(List.of(), false);
        }

        @Override
        public ReactionSources listReactionSources(List<String> ids) {
            v2Calls.add("sources " + ids.size());
            List<ReactionSource> items = new ArrayList<>();
            for (String id : ids) {
                if (!id.endsWith("7")) { // ids ending in 7 are in no readable version
                    items.add(new ReactionSource(id, "r" + id, "feature", "bm", "5", "owner", LocalDate.of(2026, 12, 1)));
                }
            }
            return new ReactionSources(items);
        }

        @Override
        public String getReactionModelVcml(String reactionId) throws ApiException {
            v2Calls.add("model " + reactionId);
            if (reactionId.equals("404")) {
                throw new ApiException(404, "no", null, "{\"type\":\"/api/problems/not-found\",\"title\":\"Not found\","
                        + "\"status\":404,\"detail\":\"No reaction 404 that you can read.\"}");
            }
            return "<Model/>";
        }
    };

    private DictionaryV2Facade facade(boolean on) {
        return new DictionaryV2Facade(rpc, v2, () -> on);
    }

    private static final int ALL_COMPOUND_FIELDS = FormalSpeciesType.COMPOUND_ALIAS | FormalSpeciesType.COMPOUND_CASID
            | FormalSpeciesType.COMPOUND_FORMULA | FormalSpeciesType.COMPOUND_KEGGID;

    @Test
    public void offEveryCallGoesToRpcAndNoneToV2() throws Exception {
        DictionaryV2Facade f = facade(false);
        f.getDatabaseSpecies("%ATP%", false, FormalSpeciesType.compound, ALL_COMPOUND_FIELDS, 200, false);
        f.getUserReactionDescriptions(new ReactionQuerySpec("%a%", null));
        f.getReactionStepInfos(new KeyValue[]{new KeyValue("1")});
        assertEquals("<rpc/>", f.getReactionStepAsModel(new KeyValue("1")));
        assertEquals(List.of("getDatabaseSpecies", "getUserReactionDescriptions", "getReactionStepInfos",
                "getReactionStepAsModel"), rpcCalls);
        assertEquals(List.of(), v2Calls);
    }

    @Test
    public void onEveryCallGoesToV2AndNoneToRpc() throws Exception {
        DictionaryV2Facade f = facade(true);
        f.getDatabaseSpecies("%ATP%", false, FormalSpeciesType.compound, ALL_COMPOUND_FIELDS, 200, false);
        f.getUserReactionDescriptions(new ReactionQuerySpec("%a%", null));
        f.getReactionStepInfos(new KeyValue[]{new KeyValue("1")});
        assertEquals("<Model/>", f.getReactionStepAsModel(new KeyValue("1")));
        assertEquals(List.of(), rpcCalls);
        assertEquals(4, v2Calls.size());
    }

    @Test
    public void aSpeciesSearchSendsTheDesktopsFieldsScopeAndLimit() throws Exception {
        DBFormalSpecies[] found = facade(true).getDatabaseSpecies("%ATP%", true, FormalSpeciesType.compound,
                ALL_COMPOUND_FIELDS, 200, true);
        assertEquals("compounds %ATP% [name, kegg-id, cas-id, formula] mine 200", v2Calls.get(0));
        assertEquals(1, found.length);
        facade(true).getDatabaseSpecies("%K%", false, FormalSpeciesType.enzyme, FormalSpeciesType.ENZYME_ECNUMBER, -1, false);
        assertEquals("enzymes %K% [ec-number] all 1000", v2Calls.get(1));
        assertNull(facade(true).getDatabaseSpecies("%K%", true, FormalSpeciesType.protein,
                FormalSpeciesType.PROTEIN_ALIAS, 5000, false), "nothing found is null, as from RPC");
        assertEquals("proteins %K% [name] bound 1000", v2Calls.get(2));
    }

    @Test
    public void theBioModelSpeciesSearchSendsTheDesktopsPatterns() throws Exception {
        FormalSpeciesType.MatchSearchFormalSpeciesType match = new FormalSpeciesType.MatchSearchFormalSpeciesType();
        match.setSQLMatchCriteria(new String[]{"%RAN%", "%GTP%"});
        DBFormalSpecies[] found = facade(true).getDatabaseSpecies(null, false, match, 0, -1, true);
        assertEquals("matches [%RAN%, %GTP%] 10000", v2Calls.get(0));
        DBFormalSpecies.MatchedVCDocumentsFromSearch docs = (DBFormalSpecies.MatchedVCDocumentsFromSearch) found[0];
        assertEquals(List.of("301", "300"), docs.getMatchedVCDocumentInfos().stream()
                .map(i -> i.getVersion().getVersionKey().toString()).toList());
    }

    @Test
    public void aSearchByRoleKeepsItsRoles() throws Exception {
        ReactionQuerySpec spec = new ReactionQuerySpec("%ATP%", null, null, null, "%ADP%", null);
        facade(true).getUserReactionDescriptions(spec);
        assertTrue(v2Calls.get(0).contains("reactantName=%ATP%") && v2Calls.get(0).contains("productName=%ADP%")
                && v2Calls.get(0).endsWith(" 5000"), v2Calls.get(0));
    }

    @Test
    public void reactionSourcesGoInCallsOf200AndAreJoined() throws Exception {
        KeyValue[] keys = new KeyValue[450];
        for (int i = 0; i < keys.length; i++) {
            keys[i] = new KeyValue(String.valueOf(1000 + i));
        }
        ReactionStepInfo[] infos = facade(true).getReactionStepInfos(keys);
        assertEquals(List.of("sources 200", "sources 200", "sources 50"), v2Calls);
        assertEquals(450 - 45, infos.length); // the 45 ids ending in 7 are in no readable version
        assertNull(facade(true).getReactionStepInfos(new KeyValue[]{new KeyValue("7")}), "none is null, as from RPC");
    }

    @Test
    public void anUnreadableReactionIsNotFoundAsTheDialogsExpect() {
        DataAccessException e = assertThrows(DataAccessException.class,
                () -> facade(true).getReactionStepAsModel(new KeyValue("404")));
        assertInstanceOf(ObjectNotFoundException.class, e);
        assertEquals(List.of(), rpcCalls);
    }

    @Test
    public void aSearchTheServerCannotTakeIsRefusedLocally() {
        assertThrows(DataAccessException.class, () -> facade(true).getDatabaseSpecies("%a%", false,
                FormalSpeciesType.compound, FormalSpeciesType.ENZYME_ECNUMBER, 200, false));
        assertEquals(List.of(), v2Calls);
        assertEquals(List.of(), rpcCalls);
    }

    // ------------------------------------------------------------------ the wiring, over HTTP

    private HttpServer server;
    private final List<String> httpPaths = Collections.synchronizedList(new ArrayList<>());
    private final List<String> httpQueries = Collections.synchronizedList(new ArrayList<>());

    @AfterEach
    public void stop() {
        System.clearProperty(DictionaryV2Facade.SWITCH_PROPERTY);
        if (server != null) {
            server.stop(0);
        }
    }

    private LocalUserMetaDbServerMessaging messaging() throws Exception {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/api/v2/dictionary", exchange -> {
            httpPaths.add(exchange.getRequestURI().getPath() + " " + exchange.getRequestHeaders().getFirst(ClientIdentification.CLIENT_HEADER));
            httpQueries.add(String.valueOf(exchange.getRequestURI().getRawQuery()));
            boolean model = exchange.getRequestURI().getPath().endsWith("/model");
            byte[] bytes = (model ? "<Model Name=\"m\"/>" : "{\"items\":[],\"truncated\":false}").getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", model ? "application/xml" : "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
            exchange.close();
        });
        server.start();
        VCellApiClient apiClient = new VCellApiClient("localhost", server.getAddress().getPort(), "/api/v0", true, true, true);
        apiClient.createDefaultQuarkusClient(true);
        RpcSender sender = new RpcSender() {
            @Override
            public Object sendRpcMessage(cbit.vcell.message.VCellQueue queue, cbit.vcell.message.VCRpcRequest request,
                                         boolean returnRequired, int timeoutMS, String[] specialProperties,
                                         Object[] specialValues, UserLoginInfo userLoginInfo) {
                rpcCalls.add(request.getMethodName());
                return request.getMethodName().equals("getReactionStepAsModel") ? "<rpc/>" : null;
            }

            @Override
            public MessageEvent[] getMessageEvents() throws IOException {
                return new MessageEvent[0];
            }
        };
        UserLoginInfo login = new UserLoginInfo("tester");
        login.setUser(new org.vcell.util.document.User("tester", new KeyValue("17")));
        return new LocalUserMetaDbServerMessaging(login, sender, apiClient);
    }

    @Test
    public void theDesktopsConnectionUsesV2WhenTheSwitchIsOn() throws Exception {
        System.setProperty(DictionaryV2Facade.SWITCH_PROPERTY, "true");
        LocalUserMetaDbServerMessaging m = messaging();
        assertNull(m.getDatabaseSpecies("%ATP%", false, FormalSpeciesType.compound, ALL_COMPOUND_FIELDS, 200, false));
        assertNull(m.getUserReactionDescriptions(new ReactionQuerySpec("%A%", null, null, null, "%B%", null)));
        assertEquals("<Model Name=\"m\"/>", m.getReactionStepAsModel(new KeyValue("91")));
        // the generated client's parameters land on the right query names, and every call, the hand-built VCML read
        // included, goes through the connection's request interceptors (identification here; the sign-in's token
        // interceptor is chained after it on a signed-in connection)
        java.util.Set<String> compounds = java.util.Set.of(httpQueries.get(0).split("&"));
        assertEquals(java.util.Set.of("pattern=%25ATP%25", "field=name", "field=kegg-id", "field=cas-id", "field=formula",
                "limit=200", "scope=all"), compounds);
        assertEquals(java.util.Set.of("reactantName=%25A%25", "productName=%25B%25", "limit=5000"),
                java.util.Set.of(httpQueries.get(1).split("&")));
        assertTrue(httpPaths.stream().allMatch(p -> p.endsWith(" " + ClientIdentification.DESKTOP_CLIENT_NAME)), httpPaths.toString());
        assertEquals(List.of("/api/v2/dictionary/compounds", "/api/v2/dictionary/reactions",
                "/api/v2/dictionary/reactions/91/model"), httpPaths.stream().map(p -> p.split(" ")[0]).toList());
        assertEquals(List.of(), rpcCalls);
    }

    @Test
    public void theDesktopsConnectionUsesRpcWhenTheSwitchIsOff() throws Exception {
        LocalUserMetaDbServerMessaging m = messaging();
        assertEquals("<rpc/>", m.getReactionStepAsModel(new KeyValue("91")));
        m.getUserReactionDescriptions(new ReactionQuerySpec("%a%", null));
        assertEquals(List.of("getReactionStepAsModel", "getUserReactionDescriptions"), rpcCalls);
        assertEquals(List.of(), httpPaths);
    }
}
