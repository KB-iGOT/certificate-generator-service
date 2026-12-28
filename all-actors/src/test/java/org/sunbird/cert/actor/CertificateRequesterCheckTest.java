package org.sunbird.cert.actor;

import akka.actor.ActorRef;
import akka.actor.ActorSystem;
import akka.actor.Props;
import akka.testkit.javadsl.TestKit;
import org.junit.AfterClass;
import org.junit.Assert;
import org.junit.Test;
import org.sunbird.BaseException;
import org.sunbird.JsonKeys;
import org.sunbird.cert.actor.operation.CertActorOperation;
import org.sunbird.cert.actor.operation.MilestoneAchievementActorOperation;
import org.sunbird.request.Request;
import scala.collection.JavaConverters;
import scala.concurrent.duration.Duration;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * The check that the token user is the requested user must run on the learner routes whatever the request body
 * says: isAdmin in the body must not skip it.
 */
public class CertificateRequesterCheckTest {

    private static final ActorSystem system = ActorSystem.create("requesterCheck");
    private static final List<String> AUTH_ERRORS = Arrays.asList(
            "Token is not proper",
            "You are not authorized to get the certificate for other user",
            "You are not authorized to get the milestone achievement for other user");

    @AfterClass
    public static void tearDown() {
        TestKit.shutdownActorSystem(system);
    }

    private Request request(String operation, Object isAdmin) {
        Request request = new Request();
        request.setOperation(operation);
        Map<String, Object> body = new HashMap<>();
        body.put(JsonKeys.COURSE_ID, "do_course_of_someone_else");
        body.put(JsonKeys.BATCH_ID, "batch_1");
        body.put(JsonKeys.USER_ID, "some-other-user");
        body.put(JsonKeys.IS_ADMIN, isAdmin);
        request.setRequest(body);
        Map<String, Object> headers = new HashMap<>();
        // a token that is not the requested user's (it does not verify at all here)
        headers.put(JsonKeys.X_AUTHENTICATED_USER_TOKEN,
                JavaConverters.asScalaBuffer(Collections.singletonList("not.a.valid.token")).toList());
        request.setHeaders(headers);
        return request;
    }

    private void assertRejected(Props props, Request request) {
        TestKit probe = new TestKit(system);
        ActorRef actor = system.actorOf(props);
        actor.tell(request, probe.getRef());
        Object reply = probe.expectMsgClass(Duration.create(40, TimeUnit.SECONDS), Object.class);
        Assert.assertTrue("expected an auth error, got " + reply, reply instanceof BaseException);
        Assert.assertTrue("expected an auth error, got: " + ((BaseException) reply).getMessage(),
                AUTH_ERRORS.contains(((BaseException) reply).getMessage()));
    }

    @Test
    public void learnerCertificateRouteIgnoresIsAdminFromBody() {
        for (Object isAdmin : Arrays.asList(Boolean.TRUE, Boolean.FALSE, "true")) {
            assertRejected(Props.create(CertificateGeneratorActor.class),
                    request(CertActorOperation.GENERATE_CERTIFICATE.getOperation(), isAdmin));
        }
    }

    @Test
    public void milestoneRouteIgnoresIsAdminFromBody() {
        for (Object isAdmin : Arrays.asList(Boolean.TRUE, Boolean.FALSE)) {
            assertRejected(Props.create(MilestoneAchievementGeneratorActor.class),
                    request(MilestoneAchievementActorOperation.GENERATE_MILESTONE_ACHIEVEMENT.getOperation(), isAdmin));
        }
    }
}
