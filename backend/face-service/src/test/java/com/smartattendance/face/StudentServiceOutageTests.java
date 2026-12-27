package com.smartattendance.face;

import com.smartattendance.face.service.StudentServiceClient;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import java.net.SocketTimeoutException;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class StudentServiceOutageTests {

    private StudentServiceClient createClient(MockRestServiceServer[] outServer) {
        StudentServiceClient client = new StudentServiceClient("http://student-internal:8084", "test-secret");
        RestTemplate rt = (RestTemplate) ReflectionTestUtils.getField(client, "restTemplate");
        assertNotNull(rt);
        outServer[0] = MockRestServiceServer.bindTo(rt).build();
        return client;
    }

    @Test
    void genuineMissingEnrollmentIsDistinctFromOutage() {
        MockRestServiceServer[] box = new MockRestServiceServer[1];
        StudentServiceClient client = createClient(box);
        box[0].expect(requestTo("http://student-internal:8084/api/student/internal/enrollment/face/stored-template?email=s@college.edu"))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("X-Service-Auth", "test-secret"))
                .andRespond(withSuccess("{\"enrolled\":false,\"status\":\"FACE_ENROLLMENT_REQUIRED\"}", MediaType.APPLICATION_JSON));

        Map<String, Object> res = client.getStoredFaceTemplate("s@college.edu", null);
        assertEquals("FACE_ENROLLMENT_REQUIRED", res.get("status"));
        assertNotEquals(Boolean.TRUE, res.get("serviceUnavailable"));
        box[0].verify();
    }

    @Test
    void service503ReturnsServiceUnavailableNotNotEnrolled() {
        MockRestServiceServer[] box = new MockRestServiceServer[1];
        StudentServiceClient client = createClient(box);
        box[0].expect(method(HttpMethod.GET))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        Map<String, Object> res = client.getStoredFaceTemplate("s@college.edu", null);
        assertEquals("SERVICE_UNAVAILABLE", res.get("status"));
        assertEquals(Boolean.TRUE, res.get("serviceUnavailable"));
        box[0].verify();
    }

    @Test
    void timeoutReturnsServiceUnavailableNotNotEnrolled() {
        MockRestServiceServer[] box = new MockRestServiceServer[1];
        StudentServiceClient client = createClient(box);
        box[0].expect(method(HttpMethod.GET))
                .andRespond(withException(new SocketTimeoutException("read timed out")));

        Map<String, Object> res = client.getStoredFaceTemplate("s@college.edu", null);
        assertEquals("SERVICE_UNAVAILABLE", res.get("status"));
        assertEquals(Boolean.TRUE, res.get("serviceUnavailable"));
        box[0].verify();
    }

    @Test
    void invalidPayloadReturnsServiceUnavailable() {
        MockRestServiceServer[] box = new MockRestServiceServer[1];
        StudentServiceClient client = createClient(box);
        box[0].expect(method(HttpMethod.GET))
                .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

        Map<String, Object> res = client.getStoredFaceTemplate("s@college.edu", null);
        assertEquals("SERVICE_UNAVAILABLE", res.get("status"));
        assertEquals(Boolean.TRUE, res.get("serviceUnavailable"));
        box[0].verify();
    }
}
