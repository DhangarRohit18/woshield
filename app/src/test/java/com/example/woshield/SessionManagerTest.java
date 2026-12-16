package com.example.woshield;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class SessionManagerTest {

    @Test
    public void resolveLandingActivity_returnsLoginWhenNotLoggedIn() {
        assertEquals(LoginActivity.class, SessionManager.resolveLandingActivity(false, null));
        assertEquals(LoginActivity.class, SessionManager.resolveLandingActivity(false, SessionManager.ROLE_USER));
        assertEquals(LoginActivity.class, SessionManager.resolveLandingActivity(false, SessionManager.ROLE_ADMIN));
    }

    @Test
    public void resolveLandingActivity_returnsAdminDashboardForAdminSession() {
        assertEquals(AdminDashboard.class, SessionManager.resolveLandingActivity(true, SessionManager.ROLE_ADMIN));
        assertEquals(AdminDashboard.class, SessionManager.resolveLandingActivity(true, "ADMIN"));
    }

    @Test
    public void resolveLandingActivity_returnsHomePageForUserOrDefaultSession() {
        assertEquals(HomePage.class, SessionManager.resolveLandingActivity(true, SessionManager.ROLE_USER));
        assertEquals(HomePage.class, SessionManager.resolveLandingActivity(true, null));
        assertEquals(HomePage.class, SessionManager.resolveLandingActivity(true, ""));
    }
}
