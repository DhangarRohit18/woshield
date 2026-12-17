const { onValueCreated } = require("firebase-functions/v2/database");
const { onSchedule } = require("firebase-functions/v2/scheduler");
const { onRequest, HttpsError, onCall } = require("firebase-functions/v2/https");
const admin = require("firebase-admin");

admin.initializeApp();

/**
 * Triggered whenever a new emergency alert is persisted under /emergencyAlerts/{alertId}.
 * Reads authorized Family Circle guardians from /circle_members/{ownerUid} and pushes
 * high-priority FCM alerts without exposing private data publicly.
 */
exports.fanoutSosToFamilyCircle = onValueCreated(
  "/emergencyAlerts/{alertId}",
  async (event) => {
    const alertData = event.data.val();
    const alertId = event.params.alertId;
    if (!alertData || !alertData.ownerUid) {
      return null;
    }

    const ownerUid = alertData.ownerUid;
    const db = admin.database();
    const membersSnap = await db.ref(`/circle_members/${ownerUid}`).once("value");
    if (!membersSnap.exists()) {
      return null;
    }

    const tokens = [];
    const notificationWrites = {};
    const now = Date.now();

    const members = membersSnap.val();
    const memberUids = Object.keys(members);
    for (const guardianUid of memberUids) {
      const record = members[guardianUid];
      const perms = record && record.permissions ? record.permissions : {};
      if (perms.canReceiveSosAlerts !== true) {
        continue;
      }

      const tokenSnap = await db.ref(`/Users/${guardianUid}/fcmToken`).once("value");
      const token = tokenSnap.val();
      if (typeof token === "string" && token.length > 0) {
        tokens.push(token);
      }

      notificationWrites[`/notifications/${guardianUid}/${alertId}`] = {
        alertId,
        type: "FAMILY_SOS",
        wardUid: ownerUid,
        triggerSource: alertData.triggerSource || "SOS",
        reason: alertData.reason || "Emergency SOS activated",
        createdAt: now,
        read: false,
      };
    }

    if (Object.keys(notificationWrites).length > 0) {
      await db.ref().update(notificationWrites);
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
  const db = admin.database();
  const now = Date.now();
  const checkInsSnap = await db
    .ref("/checkIns")
    .orderByChild("status")
    .equalTo("ACTIVE")
    .once("value");

  if (!checkInsSnap.exists()) {
    return null;
  }

  const updates = {};
  checkInsSnap.forEach((child) => {
    const item = child.val();
    const graceMs = Number(item.gracePeriodMs || 180000);
    if (item && Number(item.deadlineTimestamp) + graceMs < now && item.ownerUid) {
      const checkInId = child.key;
      const alertId = `chk_${checkInId}`;
      updates[`/checkIns/${checkInId}/status`] = "ESCALATED";
      updates[`/checkIns/${checkInId}/escalatedAt`] = now;
      updates[`/emergencyAlerts/${alertId}`] = {
        alertId,
        ownerUid: item.ownerUid,
        triggerSource: "CLOUD_CHECKIN_ESCALATION",
        reason: "Check-in deadline and grace period expired without confirmation.",
        timestamp: now,
        status: "ACTIVE",
      };
    }
  });

  if (Object.keys(updates).length > 0) {
    await db.ref().update(updates);
  }
  return null;
});

/**
 * Privileged admin role provisioning callable: verifies existing super-admin custom claim
 * before granting admin claims (prevents client-side RTDB role spoofing).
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
  await admin.database().ref(`/Users/${targetUid}/role`).set(grantAdmin ? "admin" : "user");
  return { uid: targetUid, admin: grantAdmin };
});

/**
 * Authenticated Safety Companion AI proxy keeping LLM API keys strictly server-side
 * (configured via Cloud Functions environment secrets GROQ_API_KEY / OPENAI_API_KEY).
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
