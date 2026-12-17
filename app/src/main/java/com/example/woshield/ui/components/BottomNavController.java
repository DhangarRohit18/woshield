package com.example.woshield.ui.components;

import android.app.Activity;
import android.content.Intent;

import androidx.annotation.IdRes;
import androidx.annotation.NonNull;

import com.example.woshield.FamilyDashboardActivity;
import com.example.woshield.HomePage;
import com.example.woshield.Nearby_Safe;
import com.example.woshield.NightPlanActivity;
import com.example.woshield.ProfileActivity;
import com.example.woshield.R;
import com.google.android.material.bottomnavigation.BottomNavigationView;

/**
 * Shared 5-tab navigation controller enforcing cohesive navigation across primary screens:
 * Home, Journey (NightShift / Routines), Family Circle, Community (Nearby Safe), Profile.
 */
public final class BottomNavController {

    private BottomNavController() {
    }

    public static void bind(
            @NonNull Activity activity,
            @NonNull BottomNavigationView bottomNav,
            @IdRes int currentTabId) {
        bottomNav.setSelectedItemId(currentTabId);
        bottomNav.setOnItemSelectedListener(item -> {
            int id = item.getItemId();
            if (id == currentTabId) {
                return true;
            }
            Class<?> destination = null;
            if (id == R.id.nav_home) {
                destination = HomePage.class;
            } else if (id == R.id.nav_journey) {
                destination = NightPlanActivity.class;
            } else if (id == R.id.nav_circle) {
                destination = FamilyDashboardActivity.class;
            } else if (id == R.id.nav_community) {
                destination = Nearby_Safe.class;
            } else if (id == R.id.nav_profile) {
                destination = ProfileActivity.class;
            }
            if (destination != null) {
                Intent intent = new Intent(activity, destination);
                intent.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
                activity.startActivity(intent);
                if (currentTabId != R.id.nav_home) {
                    activity.finish();
                }
                return true;
            }
            return false;
        });
    }
}
