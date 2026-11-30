package com.sgsbarber.config;

import com.sgsbarber.model.UserModel;
import com.sgsbarber.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ApiSessionConfigTest {
    private final UserRepository users = mock(UserRepository.class);
    private final ApiSessionConfig.SessionGuard guard = new ApiSessionConfig.SessionGuard(users);

    @Test void anonymousCannotListClients() throws Exception {
        var res = new MockHttpServletResponse();
        assertFalse(guard.preHandle(new MockHttpServletRequest("GET", "/api/clients"), res, new Object()));
        assertEquals(401, res.getStatus());
    }
    @Test void loginRemainsAvailable() throws Exception {
        assertTrue(guard.preHandle(new MockHttpServletRequest("POST", "/api/auth/login"), new MockHttpServletResponse(), new Object()));
    }
    @Test void clientCannotAccessAccounts() throws Exception {
        var req = authenticated("client", true, "/api/users");
        var res = new MockHttpServletResponse();
        assertFalse(guard.preHandle(req, res, new Object()));
        assertEquals(403, res.getStatus());
    }
    @Test void inactiveAccountCannotAccessApi() throws Exception {
        var req = authenticated("client", false, "/api/clients");
        var res = new MockHttpServletResponse();
        assertFalse(guard.preHandle(req, res, new Object()));
        assertEquals(401, res.getStatus());
        assertNull(req.getSession(false));
    }
    @Test void activeClientCanAccessExistingDashboardApi() throws Exception {
        assertTrue(guard.preHandle(authenticated("client", true, "/api/appointments"), new MockHttpServletResponse(), new Object()));
    }
    private MockHttpServletRequest authenticated(String role, boolean active, String path) {
        var req = new MockHttpServletRequest("GET", path);
        req.getSession().setAttribute("SGS_USER_ID", 1L);
        UserModel user = new UserModel(); user.setId(1L); user.setRole(role); user.setActive(active);
        when(users.findById(1L)).thenReturn(Optional.of(user));
        return req;
    }
}
