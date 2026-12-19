const { onDocumentCreated } = require("firebase-functions/v2/firestore");
const { onSchedule } = require("firebase-functions/v2/scheduler");
const { onRequest, HttpsError, onCall } = require("firebase-functions/v2/https");
const admin = require("firebase-admin");

admin.initializeApp();

/**
 * Triggered whenever a new emergency alert is persisted in Firestore under
 * emergencyAlerts/{alertId} (by the Android app or the ESP32-S3 hardware pendant).
 * Reads authorized Family Circle guardians from circle_members/{ownerUid}/members
 * and pushes high-priority FCM alerts without exposing private data publicly.
 */
exports.fanoutSosToFamilyCircle = onDocumentCreated(
  "emergencyAlerts/{alertId}",
  async (event) => {
    const snapshot = event.data;
    if (!snapshot) {
      return null;
    }

    const alertData = snapshot.data();
    const alertId = event.params.alertId;
    if (!alertData || !alertData.ownerUid) {
      return null;
    }

    const ownerUid = alertData.ownerUid;
    const db = admin.firestore();
    const membersSnap = await db
      .collection("circle_members")
      .doc(ownerUid)
      .collection("members")
      .get();

    if (membersSnap.empty) {
      return null;
    }

    const tokens = [];
    const batch = db.batch();
    const now = Date.now();
    let hasWrites = false;

    for (const memberDoc of membersSnap.docs) {
      const guardianUid = memberDoc.id;
      const record = memberDoc.data() || {};
      const perms = record.permissions || {};
      if (perms.canReceiveSosAlerts !== true) {
        continue;
      }

      const userSnap = await db.collection("Users").doc(guardianUid).get();
      const userData = userSnap.exists ? userSnap.data() : null;
      const token = userData && userData.fcmToken;
      if (typeof token === "string" && token.length > 0) {
        tokens.push(token);
      }

      const notifRef = db
        .collection("Users")
        .doc(guardianUid)
        .collection("notifications")
        .doc(alertId);

      batch.set(notifRef, {
        alertId,
        type: "FAMILY_SOS",
        wardUid: ownerUid,
        triggerSource: alertData.triggerSource || "SOS",
        reason: alertData.reason || "Emergency SOS activated",
        createdAt: now,
        read: false,
      });
      hasWrites = true;
    }

    if (hasWrites) {
      await batch.commit();
    }

    if (tokens.length > 0) {
      await admin.messaging().sendEachForMulticast({
        tokens,
        notification: {
          title: "WoShield Family SOS Alert",
          body: alertData.reason || "A Family Circle member triggered an emergency SOS.",
        },
        data: {
          type: "FAMILY_SOS",
          alertId: String(alertId),
          wardUid: String(ownerUid),
        },
        android: {
          priority: "high",
        },
      });
    }
    return null;
  }
);

/**
 * Scheduled overdue Smart Check-In escalation fallback in case the sender device loses power
 * or network after starting a deadline.
 */
exports.escalateOverdueCheckIns = onSchedule("every 5 minutes", async () => {
  const db = admin.firestore();
  const now = Date.now();
  const checkInsSnap = await db
    .collection("checkIns")
    .where("status", "==", "ACTIVE")
    .get();

  if (checkInsSnap.empty) {
    return null;
  }

  const batch = db.batch();
  let writeCount = 0;

  checkInsSnap.forEach((docSnap) => {
    const item = docSnap.data();
    const graceMs = Number(item.gracePeriodMs || 180000);
    const deadlineMs = Number(item.deadlineTimestamp || item.deadlineAt || 0);
    if (item && deadlineMs > 0 && deadlineMs + graceMs < now && item.ownerUid) {
      const checkInId = docSnap.id;
      const alertId = `chk_${checkInId}`;

      batch.update(docSnap.ref, {
        status: "ESCALATED",
        escalatedAt: now,
      });

      const userCheckInRef = db
        .collection("Users")
        .doc(item.ownerUid)
        .collection("checkIns")
        .doc(checkInId);
      batch.set(
        userCheckInRef,
        { status: "ESCALATED", escalatedAt: now },
        { merge: true }
      );

      const alertRef = db.collection("emergencyAlerts").doc(alertId);
      batch.set(
        alertRef,
        {
          alertId,
          ownerUid: item.ownerUid,
          triggerSource: "CLOUD_CHECKIN_ESCALATION",
          reason: "Check-in deadline and grace period expired without confirmation.",
          timestamp: now,
          status: "ACTIVE",
        },
        { merge: true }
      );

      const userAlertRef = db
        .collection("Users")
        .doc(item.ownerUid)
        .collection("alerts")
        .doc(alertId);
      batch.set(
        userAlertRef,
        {
          alertId,
          ownerUid: item.ownerUid,
          triggerSource: "CLOUD_CHECKIN_ESCALATION",
          reason: "Check-in deadline and grace period expired without confirmation.",
          timestamp: now,
          status: "ACTIVE",
        },
        { merge: true }
      );

      writeCount += 1;
    }
  });

  if (writeCount > 0) {
    await batch.commit();
  }
  return null;
});

/**
 * Privileged admin role provisioning callable: verifies existing super-admin custom claim
 * before granting admin claims (prevents client-side Firestore role spoofing).
 */
exports.setAdminRole = onCall(async (request) => {
  if (!request.auth || request.auth.token.admin !== true) {
    throw new HttpsError("permission-denied", "Admin custom claim required.");
  }
  const targetUid = request.data && request.data.targetUid;
  const grantAdmin = Boolean(request.data && request.data.admin === true);
  if (!targetUid || typeof targetUid !== "string") {
    throw new HttpsError("invalid-argument", "targetUid is required.");
  }

  await admin.auth().setCustomUserClaims(targetUid, { admin: grantAdmin });
  await admin
    .firestore()
    .collection("Users")
    .doc(targetUid)
    .set({ role: grantAdmin ? "admin" : "user" }, { merge: true });
  return { uid: targetUid, admin: grantAdmin };
});

/**
 * Authenticated Safety Companion AI proxy keeping LLM API keys strictly server-side
 * (configured via Cloud Functions environment secrets GROQ_API_KEY).
 */
exports.safetyCompanionProxy = onRequest({ cors: false }, async (req, res) => {
  if (req.method !== "POST") {
    res.status(405).json({ error: "Method Not Allowed" });
    return;
  }

  const authHeader = req.headers.authorization || "";
  if (!authHeader.startsWith("Bearer ")) {
    res.status(401).json({ error: "Firebase ID token required" });
    return;
  }

  try {
    await admin.auth().verifyIdToken(authHeader.slice("Bearer ".length));
  } catch (err) {
    res.status(401).json({ error: "Invalid Firebase ID token" });
    return;
  }

  const apiKey = process.env.GROQ_API_KEY;
  if (!apiKey) {
    res.status(503).json({
      error: "AI proxy key not configured on server. Emergency SOS and helpline guidance remain available locally.",
    });
    return;
  }

  const upstream = await fetch("https://api.groq.com/openai/v1/chat/completions", {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      Authorization: `Bearer ${apiKey}`,
    },
    body: JSON.stringify(req.body),
  });

  const payload = await upstream.text();
  res.status(upstream.status).type("application/json").send(payload);
});
