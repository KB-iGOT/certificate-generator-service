package controllers.certs;

import akka.actor.ActorRef;
import akka.actor.ActorSystem;
import akka.actor.Props;
import akka.actor.UntypedAbstractActor;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.sunbird.incredible.processor.JsonKey;
import org.sunbird.request.Request;
import org.sunbird.response.Response;
import play.Application;
import play.Mode;
import play.inject.guice.GuiceApplicationBuilder;
import play.libs.Json;
import play.mvc.Http;
import play.mvc.Result;
import play.test.Helpers;
import utils.module.ACTOR_NAMES;
import utils.module.ActorStartModule;
import utils.module.StartModule;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;
import static play.inject.Bindings.bind;

/**
 * Covers the VOLUNTEER-role /ngo wrapper route added to CertsGenerationController. Verifying the
 * success path (userId taken from a real verified token rather than the request body) would need
 * a valid RSA-signed JWT matching a configured public key, which this codebase has no test fixture
 * for; this class covers the route's reachable failure path instead: it must reject a request that
 * carries no auth token at all rather than silently falling back to the body's userId.
 */
public class CertsGenerationControllerNgoTest {
    private static final String GENERATE_NGO_URL = "/v1/ngo/certs/generate";
    private static final String COURSE_ID = "course-123";
    private static final String BATCH_ID = "batch-123";

    private ActorSystem actorSystem;
    private Application application;
    private final BlockingQueue<Request> requests = new LinkedBlockingQueue<>();

    @Before
    public void setUp() {
        actorSystem = ActorSystem.create("cert-generate-ngo-test");
        ActorRef actor = actorSystem.actorOf(Props.create(ReplyActor.class, () -> new ReplyActor(requests)));
        GuiceApplicationBuilder builder = new GuiceApplicationBuilder().in(Mode.TEST)
                .disable(StartModule.class, ActorStartModule.class);
        for (ACTOR_NAMES name : ACTOR_NAMES.values()) {
            builder = builder.overrides(bind(ActorRef.class).qualifiedWith(name.getActorName()).toInstance(actor));
        }
        application = builder.build();
        Helpers.start(application);
    }

    @After
    public void tearDown() throws Exception {
        try {
            if (application != null) {
                Helpers.stop(application);
            }
        } finally {
            if (actorSystem != null) {
                actorSystem.terminate();
                actorSystem.getWhenTerminated().toCompletableFuture().get(10, TimeUnit.SECONDS);
            }
        }
    }

    @Test
    public void generateFailsWithoutAuthToken() throws Exception {
        Result result = Helpers.route(application, new Http.RequestBuilder().method("POST")
                .uri(GENERATE_NGO_URL)
                .bodyJson(createGenerateRequest("client-supplied-user-id")));
        assertEquals(400, result.status());
        JsonNode json = Json.parse(Helpers.contentAsString(result));
        assertEquals("Token is not proper", json.get("result").get("message").asText());
        assertNull("The actor must never be reached without a valid token", requests.poll(100, TimeUnit.MILLISECONDS));
    }

    private JsonNode createGenerateRequest(String bodyUserId) {
        Map<String, Object> innerMap = new HashMap<>();
        if (bodyUserId != null) {
            innerMap.put(JsonKey.USER_ID, bodyUserId);
        }
        innerMap.put(JsonKey.COURSE_ID, COURSE_ID);
        innerMap.put(JsonKey.BATCH_ID, BATCH_ID);
        Map<String, Object> requestMap = new HashMap<>();
        requestMap.put(JsonKey.REQUEST, innerMap);
        return Json.parse(Json.stringify(Json.toJson(requestMap)));
    }

    public static class ReplyActor extends UntypedAbstractActor {
        private final BlockingQueue<Request> requests;

        public ReplyActor(BlockingQueue<Request> requests) {
            this.requests = requests;
        }

        @Override
        public void onReceive(Object message) {
            if (message instanceof Request) {
                requests.add((Request) message);
                sender().tell(new Response(), self());
            } else {
                unhandled(message);
            }
        }
    }
}
