package com.screentime.firetv.web

/**
 * Self-contained mobile-first web dashboard served directly from the Fire TV Stick.
 * Supports multiple parents (e.g. Mom & Dad) with individual names, passwords,
 * simultaneous sessions, and single-use 15-minute invite codes.
 */
object WebDashboardHtml {
    val HTML: String = """
<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,viewport-fit=cover">
<title>ScreenTime Guard — Parent Control</title>
<style>
:root {
  --bg: #0b1120;
  --surface: #131c31;
  --surface2: #1c2842;
  --border: #263554;
  --text: #f1f5f9;
  --muted: #94a3b8;
  --accent: #38bdf8;
  --green: #10b981;
  --green-bg: rgba(16,185,129,0.14);
  --amber: #f59e0b;
  --amber-bg: rgba(245,158,11,0.15);
  --red: #f43f5e;
  --red-bg: rgba(244,63,94,0.15);
  --radius: 18px;
}
* { box-sizing: border-box; -webkit-tap-highlight-color: transparent; }
body {
  margin: 0;
  font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif;
  background: radial-gradient(circle at top, #172544 0%, var(--bg) 52%);
  color: var(--text);
  min-height: 100vh;
  padding-bottom: 84px;
}
.wrap { max-width: 520px; margin: 0 auto; padding: 18px 16px; }
.hidden { display: none !important; }
header.top {
  display: flex; align-items: center; justify-content: space-between;
  margin-bottom: 16px;
}
.brand { display: flex; align-items: center; gap: 10px; }
.logo {
  width: 38px; height: 38px; border-radius: 12px;
  background: linear-gradient(135deg, #38bdf8, #6366f1);
  display: grid; place-items: center;
  box-shadow: 0 6px 20px rgba(56,189,248,0.28);
}
.brand h1 { font-size: 18px; margin: 0; letter-spacing: -0.02em; }
.brand span { font-size: 12px; color: var(--muted); display: block; }
.card {
  background: rgba(19,28,49,0.92);
  border: 1px solid var(--border);
  border-radius: var(--radius);
  padding: 18px;
  margin-bottom: 14px;
  box-shadow: 0 10px 30px rgba(0,0,0,0.25);
}
.auth-card { margin-top: 32px; padding: 26px 20px; }
.auth-card h2 { margin: 8px 0 6px; font-size: 22px; }
.auth-card p { margin: 0 0 18px; color: var(--muted); font-size: 14px; line-height: 1.5; }
label { display: block; font-size: 13px; color: var(--muted); margin-bottom: 6px; font-weight: 500; }
input[type="text"], input[type="password"], input[type="number"], input[type="time"] {
  width: 100%;
  background: var(--bg);
  border: 1px solid var(--border);
  color: var(--text);
  border-radius: 12px;
  padding: 13px 14px;
  font-size: 16px;
  margin-bottom: 14px;
  outline: none;
}
input:focus { border-color: var(--accent); }
.code-input { letter-spacing: 0.35em; text-align: center; font-size: 22px !important; font-weight: 700; }
.btn {
  display: inline-flex; align-items: center; justify-content: center; gap: 8px;
  border: none; border-radius: 13px;
  padding: 13px 16px; font-size: 15px; font-weight: 600;
  cursor: pointer; transition: transform 0.08s ease, opacity 0.15s;
  color: #fff; background: var(--surface2);
}
.btn:active { transform: scale(0.97); }
.btn:disabled { opacity: 0.55; cursor: not-allowed; }
.btn-block { width: 100%; }
.btn-sm { padding: 7px 12px; font-size: 12px; border-radius: 10px; }
.btn-primary { background: linear-gradient(135deg, #0ea5e9, #6366f1); }
.btn-green { background: #059669; }
.btn-emerald { background: linear-gradient(135deg, #10b981, #059669); }
.btn-red { background: #e11d48; }
.btn-amber { background: #d97706; }
.btn-ghost { background: transparent; border: 1px solid var(--border); color: var(--muted); padding: 8px 12px; font-size: 13px; }
.err {
  background: var(--red-bg); color: #fda4af; border: 1px solid rgba(244,63,94,0.35);
  border-radius: 12px; padding: 10px 12px; font-size: 13px; margin-bottom: 14px;
}
.banner {
  background: linear-gradient(135deg, rgba(245,158,11,0.22), rgba(234,88,12,0.2));
  border: 1px solid rgba(251,191,36,0.5);
  border-radius: var(--radius); padding: 16px; margin-bottom: 14px;
  animation: pulse 2s ease-in-out infinite;
}
@keyframes pulse {
  0%,100% { box-shadow: 0 0 0 0 rgba(245,158,11,0.25); }
  50% { box-shadow: 0 0 0 8px rgba(245,158,11,0); }
}
.banner h3 { margin: 0 0 4px; font-size: 16px; color: #fde68a; }
.banner p { margin: 0 0 12px; font-size: 13px; color: #fef3c7; }
.banner-actions { display: grid; grid-template-columns: 1fr 1fr auto; gap: 8px; }
.status-pill {
  display: inline-flex; align-items: center; gap: 6px;
  padding: 5px 12px; border-radius: 999px; font-size: 12px; font-weight: 700;
  text-transform: uppercase; letter-spacing: 0.04em;
}
.pill-green { background: var(--green-bg); color: #6ee7b7; }
.pill-red { background: var(--red-bg); color: #fda4af; }
.pill-amber { background: var(--amber-bg); color: #fcd34d; }
.pill-blue { background: rgba(56,189,248,0.16); color: #7dd3fc; }
.ring-box { display: flex; flex-direction: column; align-items: center; padding: 10px 0 6px; }
.ring-wrap { position: relative; width: 190px; height: 190px; }
.ring-wrap svg { transform: rotate(-90deg); width: 190px; height: 190px; }
.ring-center {
  position: absolute; inset: 0; display: flex; flex-direction: column;
  align-items: center; justify-content: center; text-align: center;
}
.ring-time { font-size: 36px; font-weight: 800; letter-spacing: -0.03em; line-height: 1.1; }
.ring-sub { font-size: 12px; color: var(--muted); margin-top: 4px; }
.stats-row { display: grid; grid-template-columns: 1fr 1fr; gap: 10px; margin-top: 14px; }
.stat {
  background: var(--bg); border: 1px solid var(--border); border-radius: 14px;
  padding: 12px; text-align: center;
}
.stat .val { font-size: 19px; font-weight: 700; }
.stat .lbl { font-size: 12px; color: var(--muted); margin-top: 2px; }
.actions-grid { display: grid; grid-template-columns: 1fr 1fr; gap: 10px; margin-bottom: 10px; }
.actions-sub { display: grid; grid-template-columns: 1fr 1fr; gap: 10px; }
.app-row, .parent-row {
  display: flex; align-items: center; justify-content: space-between;
  padding: 12px 0; border-bottom: 1px solid rgba(38,53,84,0.65);
}
.app-row:last-child, .parent-row:last-child { border-bottom: none; }
.app-info { min-width: 0; padding-right: 12px; }
.app-name { font-size: 15px; font-weight: 600; display: flex; align-items: center; gap: 6px; }
.app-pkg { font-size: 11px; color: var(--muted); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.badge-yt {
  background: rgba(239,68,68,0.2); color: #fca5a5;
  font-size: 10px; font-weight: 700; padding: 2px 6px; border-radius: 6px;
}
.badge-you {
  background: rgba(56,189,248,0.18); color: #7dd3fc;
  font-size: 10px; font-weight: 700; padding: 2px 6px; border-radius: 6px;
}
.parent-picker { display: flex; flex-wrap: wrap; gap: 8px; margin-bottom: 14px; }
.parent-pill {
  flex: 1; min-width: 90px;
  background: var(--bg); border: 1.5px solid var(--border); color: var(--text);
  border-radius: 12px; padding: 11px 12px; font-size: 15px; font-weight: 600;
  cursor: pointer; text-align: center;
}
.parent-pill.active { background: rgba(14,165,233,0.18); border-color: #38bdf8; color: #bae6fd; }
.invite-box {
  background: var(--bg); border: 1px dashed #38bdf8; border-radius: 14px;
  padding: 14px; text-align: center; margin: 10px 0 12px;
}
.invite-code {
  font-size: 30px; font-weight: 800; letter-spacing: 0.25em; color: #38bdf8;
  margin: 4px 0;
}
.switch { position: relative; width: 50px; height: 28px; flex-shrink: 0; }
.switch input { opacity: 0; width: 0; height: 0; }
.slider {
  position: absolute; inset: 0; background: #334155; border-radius: 999px;
  cursor: pointer; transition: 0.2s;
}
.slider:before {
  content: ""; position: absolute; width: 22px; height: 22px; left: 3px; top: 3px;
  background: #fff; border-radius: 50%; transition: 0.2s;
}
.switch input:checked + .slider { background: #10b981; }
.switch input:checked + .slider:before { transform: translateX(22px); }
.chip-row { display: flex; flex-wrap: wrap; gap: 8px; margin-bottom: 12px; }
.chip {
  background: var(--bg); border: 1px solid var(--border); color: var(--text);
  border-radius: 10px; padding: 8px 12px; font-size: 13px; font-weight: 600; cursor: pointer;
}
.chip.active { background: #0284c7; border-color: #38bdf8; }
.toggle-row {
  display: flex; align-items: center; justify-content: space-between; gap: 12px;
  padding: 10px 0;
}
.toggle-row .desc { font-size: 12px; color: var(--muted); margin-top: 2px; }
.time-row { display: grid; grid-template-columns: 1fr 1fr; gap: 10px; margin-top: 6px; }
.log-item {
  display: flex; gap: 10px; padding: 10px 0; border-bottom: 1px solid rgba(38,53,84,0.6);
  font-size: 13px;
}
.log-item:last-child { border-bottom: none; }
.log-dot { width: 9px; height: 9px; border-radius: 50%; margin-top: 5px; flex-shrink: 0; }
.log-time { font-size: 11px; color: var(--muted); margin-top: 2px; }
.perm-warn {
  background: var(--amber-bg); border: 1px solid rgba(245,158,11,0.45);
  border-radius: 14px; padding: 12px 14px; margin-bottom: 14px;
  font-size: 13px; color: #fde68a; line-height: 1.45;
}
nav.tabs {
  position: fixed; bottom: 0; left: 0; right: 0;
  background: rgba(11,17,32,0.96); backdrop-filter: blur(12px);
  border-top: 1px solid var(--border);
  display: grid; grid-template-columns: repeat(4, 1fr);
  padding: 8px 6px calc(8px + env(safe-area-inset-bottom));
}
nav.tabs button {
  background: none; border: none; color: var(--muted);
  display: flex; flex-direction: column; align-items: center; gap: 3px;
  font-size: 11px; font-weight: 600; padding: 6px 4px; cursor: pointer;
}
nav.tabs button.active { color: var(--accent); }
.toast {
  position: fixed; top: 14px; left: 50%; transform: translateX(-50%);
  background: #0f172a; border: 1px solid #38bdf8; color: #e0f2fe;
  padding: 10px 18px; border-radius: 999px; font-size: 13px; font-weight: 600;
  box-shadow: 0 10px 30px rgba(0,0,0,0.45); z-index: 99;
}
.sec-title { font-size: 15px; font-weight: 700; margin: 0 0 10px; }
.divider { height: 1px; background: var(--border); margin: 14px 0; }
.muted { color: var(--muted); font-size: 13px; }
.link-btn {
  background: none; border: none; color: var(--accent); font-size: 13px;
  font-weight: 600; cursor: pointer; padding: 10px 0 0; display: block; margin: 0 auto;
}
</style>
</head>
<body>
<div id="toast" class="toast hidden"></div>

<div class="wrap">
  <!-- FIRST-TIME SETUP VIEW (Parent #1) -->
  <div id="pairView" class="card auth-card hidden">
    <div class="logo">
      <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="white" stroke-width="2.2"><path d="M12 2l7 4v6c0 5-3.5 9.5-7 10-3.5-.5-7-5-7-10V6l7-4z"/></svg>
    </div>
    <h2>Set Up Parent Control</h2>
    <p>Enter the 6-digit setup code on your Fire TV screen. You can add the other parent (Mom/Dad) right after setup.</p>
    <div id="pairErr" class="err hidden"></div>
    <label for="pairName">Your Name (e.g. Mom or Dad)</label>
    <input id="pairName" type="text" maxlength="24" placeholder="Mom">
    <label for="pairCode">6-Digit TV Setup Code</label>
    <input id="pairCode" class="code-input" type="text" inputmode="numeric" maxlength="6" placeholder="000000" autocomplete="one-time-code">
    <label for="pairPass">Create Your Password / PIN (min 4 chars)</label>
    <input id="pairPass" type="password" placeholder="Choose a secret password">
    <label for="pairPass2">Confirm Password</label>
    <input id="pairPass2" type="password" placeholder="Re-enter password">
    <button class="btn btn-primary btn-block" onclick="submitPair()">Pair Phone & Enable Protection</button>
  </div>

  <!-- LOGIN VIEW -->
  <div id="loginView" class="card auth-card hidden">
    <div class="logo">
      <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="white" stroke-width="2.2"><rect x="3" y="11" width="18" height="11" rx="2"/><path d="M7 11V7a5 5 0 0 1 10 0v4"/></svg>
    </div>
    <h2>Parent Sign In</h2>
    <p>Select your name and enter your password to approve extra Fire TV screen time.</p>
    <div id="loginErr" class="err hidden"></div>
    <div id="parentPicker" class="parent-picker hidden"></div>
    <label for="loginPass">Password</label>
    <input id="loginPass" type="password" placeholder="Enter your password" onkeydown="if(event.key==='Enter') submitLogin()">
    <button class="btn btn-primary btn-block" onclick="submitLogin()">Unlock Parent Dashboard</button>
    <button id="btnShowJoin" class="link-btn hidden" onclick="showJoinView()">Have an invite code? Join as 2nd Parent</button>
  </div>

  <!-- SECOND PARENT INVITE JOIN VIEW -->
  <div id="joinView" class="card auth-card hidden">
    <div class="logo">
      <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="white" stroke-width="2.2"><path d="M16 21v-2a4 4 0 0 0-4-4H5a4 4 0 0 0-4 4v2"/><circle cx="8.5" cy="7" r="4"/><line x1="20" y1="8" x2="20" y2="14"/><line x1="23" y1="11" x2="17" y2="11"/></svg>
    </div>
    <h2>Join as 2nd Parent</h2>
    <p>Enter the 6-digit invite code shared by the other parent and create your own private password.</p>
    <div id="joinErr" class="err hidden"></div>
    <label for="joinName">Your Name (e.g. Dad or Mom)</label>
    <input id="joinName" type="text" maxlength="24" placeholder="Dad">
    <label for="joinCode">6-Digit Invite Code</label>
    <input id="joinCode" class="code-input" type="text" inputmode="numeric" maxlength="6" placeholder="000000">
    <label for="joinPass">Create Your Own Password (min 4 chars)</label>
    <input id="joinPass" type="password" placeholder="Choose a secret password">
    <button class="btn btn-primary btn-block" onclick="submitJoin()">Join & Sign In</button>
    <button class="link-btn" onclick="boot()">Back to Sign In</button>
  </div>

  <!-- MAIN AUTHENTICATED APP -->
  <div id="appView" class="hidden">
    <header class="top">
      <div class="brand">
        <div class="logo">
          <svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="white" stroke-width="2.2"><path d="M12 2l7 4v6c0 5-3.5 9.5-7 10-3.5-.5-7-5-7-10V6l7-4z"/></svg>
        </div>
        <div>
          <h1>ScreenTime Guard</h1>
          <span id="hdrSub">Fire TV Stick</span>
        </div>
      </div>
      <button class="btn btn-ghost" onclick="logout()">Sign Out</button>
    </header>

    <!-- TAB 1: CONTROL -->
    <section id="tabControl">
      <div id="permWarning" class="perm-warn hidden"></div>

      <div id="reqBanner" class="banner hidden">
        <h3>Kid Requested More Time</h3>
        <p id="reqBannerText">Asked for extra time on YouTube.</p>
        <div class="banner-actions">
          <button class="btn btn-emerald" onclick="doAction('grant_30','Added +30 min')">+30 min</button>
          <button class="btn btn-primary" onclick="doAction('grant_60','Added +1 hour')">+1 hour</button>
          <button class="btn btn-ghost" style="color:#fef3c7;border-color:rgba(254,243,199,0.4)" onclick="doAction('dismiss_request','Request dismissed')">Dismiss</button>
        </div>
      </div>

      <div class="card">
        <div style="display:flex;align-items:center;justify-content:space-between;margin-bottom:6px">
          <span id="statusPill" class="status-pill pill-blue">Loading...</span>
          <span id="fgAppBadge" class="muted">Home Screen</span>
        </div>
        <div class="ring-box">
          <div class="ring-wrap">
            <svg viewBox="0 0 190 190">
              <circle cx="95" cy="95" r="80" fill="none" stroke="#1e293b" stroke-width="14"/>
              <circle id="ringArc" cx="95" cy="95" r="80" fill="none" stroke="#38bdf8" stroke-width="14" stroke-linecap="round" stroke-dasharray="502.65" stroke-dashoffset="0"/>
            </svg>
            <div class="ring-center">
              <div id="ringTime" class="ring-time">--:--</div>
              <div id="ringSub" class="ring-sub">remaining</div>
            </div>
          </div>
        </div>
        <div class="stats-row">
          <div class="stat">
            <div id="statSession" class="val">0m / 60m</div>
            <div class="lbl">This Session</div>
          </div>
          <div class="stat">
            <div id="statToday" class="val">0m</div>
            <div class="lbl">Watched Today</div>
          </div>
        </div>
      </div>

      <div class="card">
        <div class="sec-title">Quick Parent Approval</div>
        <div class="actions-grid">
          <button class="btn btn-emerald" onclick="doAction('grant_30','Added +30 min')">+30 Minutes</button>
          <button class="btn btn-primary" onclick="doAction('grant_60','Added +1 hour')">+1 Hour</button>
        </div>
        <div class="actions-sub">
          <button class="btn btn-green" onclick="doAction('grant_day','Unlocked rest of day')">Unlock Today</button>
          <button class="btn btn-red" onclick="doAction('lock_now','Locked now')">Lock Now</button>
        </div>
        <button class="btn btn-ghost btn-block" style="margin-top:10px" onclick="doAction('reset_session','Session timer reset')">Reset Session Timer</button>
      </div>
    </section>

    <!-- TAB 2: APPS -->
    <section id="tabApps" class="hidden">
      <div class="card">
        <div style="display:flex;align-items:center;justify-content:space-between;margin-bottom:8px">
          <div class="sec-title" style="margin:0">Monitored Apps</div>
          <button class="btn btn-primary" style="padding:8px 14px;font-size:13px" onclick="saveApps()">Save</button>
        </div>
        <p class="muted" style="margin:0 0 10px">Selected apps count toward the screen time limit and are blocked when time runs out.</p>
        <div id="appsList"><div class="muted">Loading Fire TV apps...</div></div>
      </div>
    </section>

    <!-- TAB 3: LIMITS, PARENTS & SETTINGS -->
    <section id="tabLimits" class="hidden">
      <!-- BOTH PARENTS CARD -->
      <div class="card">
        <div class="sec-title">Parents (Both Phones Can Control)</div>
        <p class="muted" style="margin:0 0 8px">Add both Mom &amp; Dad with separate passwords. Both stay signed in at the same time, and the Activity log shows who approved time.</p>
        <div id="parentsList"><div class="muted">Loading parents...</div></div>

        <div id="activeInviteBox" class="invite-box hidden">
          <div class="muted">2nd Parent Invite Code (valid 15 min)</div>
          <div id="inviteCodeVal" class="invite-code">------</div>
          <div class="muted" style="margin-bottom:10px">On the other phone, open this same URL and tap <strong>Join as 2nd Parent</strong>.</div>
          <button class="btn btn-ghost btn-sm" onclick="cancelInvite()">Cancel Invite</button>
        </div>

        <button class="btn btn-primary btn-block" style="margin-top:10px" onclick="createInvite()">Generate Invite Code for Other Parent</button>

        <div class="divider"></div>
        <div class="muted" style="margin-bottom:8px"><strong>Or add directly right here:</strong></div>
        <label for="addParentName">Name (e.g. Dad or Mom)</label>
        <input id="addParentName" type="text" maxlength="24" placeholder="Dad">
        <label for="addParentPass">Temporary Password (min 4 chars)</label>
        <input id="addParentPass" type="password" placeholder="Choose a password">
        <button class="btn btn-block" onclick="addParentDirect()">+ Add Parent Account</button>
      </div>

      <div class="card">
        <div class="sec-title">Watch Limit Per Session</div>
        <div class="chip-row" id="limitChips">
          <button class="chip" onclick="setLimitVal(15)">15m</button>
          <button class="chip" onclick="setLimitVal(30)">30m</button>
          <button class="chip" onclick="setLimitVal(45)">45m</button>
          <button class="chip" onclick="setLimitVal(60)">60m</button>
          <button class="chip" onclick="setLimitVal(90)">90m</button>
          <button class="chip" onclick="setLimitVal(120)">120m</button>
        </div>
        <label for="inpLimit">Custom Session Limit (minutes)</label>
        <input id="inpLimit" type="number" min="5" max="360" value="60">

        <label for="inpWarn">Warning Banner Before Lock (minutes, 0 = off)</label>
        <input id="inpWarn" type="number" min="0" max="30" value="5">

        <div class="divider"></div>

        <div class="toggle-row">
          <div>
            <strong>Daily Maximum Cap</strong>
            <div class="desc">Lock after total daily watch time</div>
          </div>
          <label class="switch"><input id="chkDailyCap" type="checkbox"><span class="slider"></span></label>
        </div>
        <div id="dailyCapBox" class="hidden">
          <label for="inpDailyCap">Max Minutes Per Day</label>
          <input id="inpDailyCap" type="number" min="15" max="720" value="180">
        </div>

        <div class="divider"></div>

        <div class="toggle-row">
          <div>
            <strong>Bedtime / Quiet Hours</strong>
            <div class="desc">Auto-lock monitored apps overnight</div>
          </div>
          <label class="switch"><input id="chkBedtime" type="checkbox"><span class="slider"></span></label>
        </div>
        <div id="bedtimeBox" class="time-row hidden">
          <div>
            <label for="inpBedStart">Start</label>
            <input id="inpBedStart" type="time" value="20:30">
          </div>
          <div>
            <label for="inpBedEnd">End</label>
            <input id="inpBedEnd" type="time" value="07:00">
          </div>
        </div>

        <div class="divider"></div>

        <div class="toggle-row">
          <div>
            <strong>Protect Fire TV Settings</strong>
            <div class="desc">Stops kids from force-stopping or uninstalling</div>
          </div>
          <label class="switch"><input id="chkProtectSettings" type="checkbox"><span class="slider"></span></label>
        </div>
        <button id="btnUnlockSettings" class="btn btn-amber btn-block" style="margin-bottom:12px" onclick="doAction('allow_settings_10','Settings unlocked for 10 min')">Allow Settings for 10 Minutes</button>

        <button class="btn btn-primary btn-block" onclick="saveSettings()">Save Limits &amp; Schedule</button>
      </div>

      <div class="card">
        <div class="sec-title">Your Account Security</div>
        <label for="inpOldPwd">Current Password</label>
        <input id="inpOldPwd" type="password" placeholder="Current password">
        <label for="inpNewPwd">New Password</label>
        <input id="inpNewPwd" type="password" placeholder="New password (min 4 chars)">
        <button class="btn btn-block" style="margin-bottom:12px" onclick="changePassword()">Change My Password</button>
        <div class="divider"></div>
        <button class="btn btn-red btn-block" onclick="unpairDevice()">Unpair All Phones &amp; Reset Setup</button>
      </div>
    </section>

    <!-- TAB 4: ACTIVITY -->
    <section id="tabLogs" class="hidden">
      <div class="card">
        <div class="sec-title">Recent Activity</div>
        <div id="logsList"><div class="muted">No events recorded yet.</div></div>
      </div>
    </section>
  </div>
</div>

<nav id="bottomNav" class="tabs hidden">
  <button id="navControl" class="active" onclick="switchTab('Control')">
    <svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><circle cx="12" cy="12" r="9"/><path d="M12 7v5l3 2"/></svg>
    Control
  </button>
  <button id="navApps" onclick="switchTab('Apps')">
    <svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><rect x="3" y="3" width="7" height="7" rx="1.5"/><rect x="14" y="3" width="7" height="7" rx="1.5"/><rect x="3" y="14" width="7" height="7" rx="1.5"/><rect x="14" y="14" width="7" height="7" rx="1.5"/></svg>
    Apps
  </button>
  <button id="navLimits" onclick="switchTab('Limits')">
    <svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><path d="M4 21v-7M4 10V3M12 21v-9M12 8V3M20 21v-5M20 12V3M1 14h6M9 8h6M17 16h6"/></svg>
    Limits
  </button>
  <button id="navLogs" onclick="switchTab('Logs')">
    <svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><path d="M9 5H7a2 2 0 0 0-2 2v12a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2V7a2 2 0 0 0-2-2h-2"/><rect x="9" y="3" width="6" height="4" rx="1"/><path d="M9 12h6M9 16h4"/></svg>
    Activity
  </button>
</nav>

<script>
var csrfToken = '';
var currentParentId = '';
var currentParentName = '';
var selectedLoginParentId = '';
var pollTimer = null;
var limitsLoadedOnce = false;

function el(id) { return document.getElementById(id); }

function showToast(msg) {
  var t = el('toast');
  t.textContent = msg;
  t.classList.remove('hidden');
  clearTimeout(window._toastT);
  window._toastT = setTimeout(function() { t.classList.add('hidden'); }, 2600);
}

function api(path, opts) {
  opts = opts || {};
  opts.headers = opts.headers || {};
  if (opts.method === 'POST') {
    opts.headers['Content-Type'] = 'application/json';
    if (csrfToken) opts.headers['X-CSRF-Token'] = csrfToken;
  }
  return fetch(path, opts).then(function(r) {
    return r.json().catch(function() { return {}; }).then(function(data) {
      return { ok: r.ok, status: r.status, data: data };
    });
  });
}

function hideAllAuth() {
  el('pairView').classList.add('hidden');
  el('loginView').classList.add('hidden');
  el('joinView').classList.add('hidden');
  el('appView').classList.add('hidden');
  el('bottomNav').classList.add('hidden');
}

function boot() {
  api('/api/boot').then(function(res) {
    if (!res.ok) return;
    hideAllAuth();
    if (res.data.authenticated) {
      csrfToken = res.data.csrfToken || '';
      currentParentId = res.data.currentParentId || '';
      currentParentName = res.data.currentParentName || '';
      showApp();
    } else if (!res.data.paired) {
      el('pairView').classList.remove('hidden');
    } else {
      renderLoginPicker(res.data.parents || []);
      el('btnShowJoin').classList.toggle('hidden', !res.data.inviteActive);
      el('loginView').classList.remove('hidden');
    }
  });
}

function renderLoginPicker(parents) {
  var box = el('parentPicker');
  if (!parents.length) {
    box.classList.add('hidden');
    selectedLoginParentId = '';
    return;
  }
  if (!selectedLoginParentId || !parents.some(function(p) { return p.id === selectedLoginParentId; })) {
    selectedLoginParentId = parents[0].id;
  }
  var html = '';
  for (var i = 0; i < parents.length; i++) {
    var p = parents[i];
    var cls = p.id === selectedLoginParentId ? 'parent-pill active' : 'parent-pill';
    html += '<button type="button" class="' + cls + '" onclick="pickLoginParent(\'' + escapeHtml(p.id) + '\')">' + escapeHtml(p.name) + '</button>';
  }
  box.innerHTML = html;
  box.classList.remove('hidden');
}

function pickLoginParent(id) {
  selectedLoginParentId = id;
  var btns = document.querySelectorAll('#parentPicker .parent-pill');
  api('/api/boot').then(function(res) {
    if (res.ok) renderLoginPicker(res.data.parents || []);
  });
}

function showJoinView() {
  hideAllAuth();
  el('joinErr').classList.add('hidden');
  el('joinView').classList.remove('hidden');
}

function submitPair() {
  var name = el('pairName').value.trim() || 'Parent 1';
  var code = el('pairCode').value.trim();
  var p1 = el('pairPass').value;
  var p2 = el('pairPass2').value;
  el('pairErr').classList.add('hidden');
  if (code.length !== 6) {
    el('pairErr').textContent = 'Enter the 6-digit setup code shown on your TV.';
    el('pairErr').classList.remove('hidden');
    return;
  }
  if (p1.length < 4) {
    el('pairErr').textContent = 'Password must be at least 4 characters.';
    el('pairErr').classList.remove('hidden');
    return;
  }
  if (p1 !== p2) {
    el('pairErr').textContent = 'Passwords do not match.';
    el('pairErr').classList.remove('hidden');
    return;
  }
  api('/api/pair', {
    method: 'POST',
    body: JSON.stringify({ name: name, code: code, password: p1 })
  }).then(function(res) {
    if (!res.ok) {
      el('pairErr').textContent = res.data.error || 'Pairing failed.';
      el('pairErr').classList.remove('hidden');
      return;
    }
    csrfToken = res.data.csrfToken || '';
    currentParentId = res.data.currentParentId || '';
    currentParentName = res.data.currentParentName || name;
    showApp();
    showToast('Paired! Welcome, ' + currentParentName);
  });
}

function submitJoin() {
  var name = el('joinName').value.trim();
  var code = el('joinCode').value.trim();
  var pwd = el('joinPass').value;
  el('joinErr').classList.add('hidden');
  if (!name) {
    el('joinErr').textContent = 'Enter your name (e.g. Mom or Dad).';
    el('joinErr').classList.remove('hidden');
    return;
  }
  if (code.length !== 6) {
    el('joinErr').textContent = 'Enter the 6-digit invite code.';
    el('joinErr').classList.remove('hidden');
    return;
  }
  if (pwd.length < 4) {
    el('joinErr').textContent = 'Password must be at least 4 characters.';
    el('joinErr').classList.remove('hidden');
    return;
  }
  api('/api/parents/join', {
    method: 'POST',
    body: JSON.stringify({ name: name, code: code, password: pwd })
  }).then(function(res) {
    if (!res.ok) {
      el('joinErr').textContent = res.data.error || 'Could not join.';
      el('joinErr').classList.remove('hidden');
      return;
    }
    csrfToken = res.data.csrfToken || '';
    currentParentId = res.data.currentParentId || '';
    currentParentName = res.data.currentParentName || name;
    showApp();
    showToast('Welcome, ' + currentParentName + '!');
  });
}

function submitLogin() {
  var p = el('loginPass').value;
  el('loginErr').classList.add('hidden');
  api('/api/login', {
    method: 'POST',
    body: JSON.stringify({ parentId: selectedLoginParentId, password: p })
  }).then(function(res) {
    if (!res.ok) {
      el('loginErr').textContent = res.data.error || 'Wrong password.';
      el('loginErr').classList.remove('hidden');
      return;
    }
    csrfToken = res.data.csrfToken || '';
    currentParentId = res.data.currentParentId || '';
    currentParentName = res.data.currentParentName || '';
    el('loginPass').value = '';
    showApp();
  });
}

function logout() {
  api('/api/logout', { method: 'POST', body: '{}' }).then(function() {
    clearInterval(pollTimer);
    csrfToken = '';
    currentParentId = '';
    currentParentName = '';
    limitsLoadedOnce = false;
    boot();
  });
}

function showApp() {
  hideAllAuth();
  el('appView').classList.remove('hidden');
  el('bottomNav').classList.remove('hidden');
  refreshStatus();
  clearInterval(pollTimer);
  pollTimer = setInterval(refreshStatus, 2500);
}

function switchTab(name) {
  ['Control', 'Apps', 'Limits', 'Logs'].forEach(function(t) {
    el('tab' + t).classList.toggle('hidden', t !== name);
    el('nav' + t).classList.toggle('active', t === name);
  });
  if (name === 'Apps') loadApps();
  if (name === 'Limits') loadParents();
}

function fmtClock(sec) {
  sec = Math.max(0, Math.floor(sec));
  var m = Math.floor(sec / 60);
  var s = sec % 60;
  return m + ':' + (s < 10 ? '0' : '') + s;
}

function fmtDur(sec) {
  sec = Math.max(0, Math.floor(sec));
  var h = Math.floor(sec / 3600);
  var m = Math.floor((sec % 3600) / 60);
  if (h > 0) return h + 'h ' + m + 'm';
  return m + 'm';
}

function refreshStatus() {
  api('/api/status').then(function(res) {
    if (res.status === 401) {
      clearInterval(pollTimer);
      boot();
      return;
    }
    if (!res.ok) return;
    var d = res.data;
    if (d.currentParentName) currentParentName = d.currentParentName;

    var missing = [];
    if (!d.hasUsagePermission) missing.push('Usage Access');
    if (!d.hasOverlayPermission) missing.push('Display Over Other Apps');
    if (missing.length > 0) {
      el('permWarning').textContent = 'Missing Fire TV permissions: ' + missing.join(', ') + '. Run setup script or enable on TV.';
      el('permWarning').classList.remove('hidden');
    } else {
      el('permWarning').classList.add('hidden');
    }

    if (d.pendingRequest) {
      el('reqBannerText').textContent = 'Asked for extra time on ' + (d.pendingRequestApp || 'YouTube') + '.';
      el('reqBanner').classList.remove('hidden');
    } else {
      el('reqBanner').classList.add('hidden');
    }

    var pill = el('statusPill');
    var arc = el('ringArc');
    var circ = 502.65;
    if (d.unlockedForToday) {
      pill.textContent = 'Unlocked Today';
      pill.className = 'status-pill pill-green';
      el('ringTime').textContent = 'Free';
      el('ringSub').textContent = 'resets at midnight';
      arc.setAttribute('stroke', '#10b981');
      arc.setAttribute('stroke-dashoffset', '0');
    } else if (d.isLocked) {
      pill.textContent = d.lockReason === 'bedtime' ? 'Bedtime Lock' : (d.lockReason === 'daily_cap' ? 'Daily Cap' : 'Locked');
      pill.className = 'status-pill pill-red';
      el('ringTime').textContent = 'Locked';
      el('ringSub').textContent = 'awaiting approval';
      arc.setAttribute('stroke', '#f43f5e');
      arc.setAttribute('stroke-dashoffset', String(circ));
    } else {
      var rem = d.sessionRemainingSeconds;
      var bud = Math.max(1, d.sessionBudgetSeconds);
      var ratio = Math.min(1, Math.max(0, rem / bud));
      if (d.isWatchingMonitoredApp) {
        pill.textContent = 'Watching Now';
        pill.className = 'status-pill pill-amber';
      } else {
        pill.textContent = 'Monitoring';
        pill.className = 'status-pill pill-blue';
      }
      el('ringTime').textContent = fmtClock(rem);
      el('ringSub').textContent = rem <= 300 ? 'ending soon' : 'left this session';
      arc.setAttribute('stroke', rem <= 300 ? '#f59e0b' : '#38bdf8');
      arc.setAttribute('stroke-dashoffset', String(circ * (1 - ratio)));
    }

    el('fgAppBadge').textContent = d.isScreenInteractive ? (d.currentForegroundLabel || 'Home') : 'TV Asleep';
    el('statSession').textContent = fmtDur(d.sessionWatchedSeconds) + ' / ' + fmtDur(d.sessionBudgetSeconds);
    el('statToday').textContent = fmtDur(d.todayTotalSeconds);
    el('hdrSub').textContent = (currentParentName ? 'Signed in as ' + currentParentName + ' • ' : '') + d.monitoredCount + ' app(s)';

    if (!limitsLoadedOnce) {
      limitsLoadedOnce = true;
      setLimitVal(d.sessionLimitMinutes);
      el('inpWarn').value = d.warningMinutes;
      el('chkDailyCap').checked = d.dailyCapEnabled;
      el('inpDailyCap').value = d.dailyCapMinutes;
      el('dailyCapBox').classList.toggle('hidden', !d.dailyCapEnabled);
      el('chkBedtime').checked = d.bedtimeEnabled;
      el('inpBedStart').value = d.bedtimeStart;
      el('inpBedEnd').value = d.bedtimeEnd;
      el('bedtimeBox').classList.toggle('hidden', !d.bedtimeEnabled);
      el('chkProtectSettings').checked = d.protectSettings;
    }

    el('btnUnlockSettings').classList.toggle('hidden', !d.protectSettings);
    el('btnUnlockSettings').textContent = d.settingsTempUnlockActive
      ? 'Settings Unlocked (temp active)'
      : 'Allow Settings for 10 Minutes';

    renderLogs(d.logs || []);
  });
}

function loadParents() {
  api('/api/parents').then(function(res) {
    if (!res.ok) return;
    var list = res.data.parents || [];
    var myId = res.data.currentParentId || currentParentId;
    var box = el('parentsList');
    var html = '';
    for (var i = 0; i < list.length; i++) {
      var p = list[i];
      var isMe = p.id === myId;
      var badge = isMe ? '<span class="badge-you">You</span>' : '';
      var rmBtn = (list.length > 1)
        ? '<button class="btn btn-ghost btn-sm" onclick="removeParent(\'' + escapeHtml(p.id) + '\',\'' + escapeHtml(p.name) + '\')">Remove</button>'
        : '<span class="muted" style="font-size:11px">Primary</span>';
      html += '<div class="parent-row"><div class="app-info"><div class="app-name">' + escapeHtml(p.name) + badge + '</div></div>' + rmBtn + '</div>';
    }
    box.innerHTML = html || '<div class="muted">No parents found.</div>';

    if (res.data.inviteCode) {
      el('inviteCodeVal').textContent = res.data.inviteCode.substring(0, 3) + ' ' + res.data.inviteCode.substring(3);
      el('activeInviteBox').classList.remove('hidden');
    } else {
      el('activeInviteBox').classList.add('hidden');
    }
  });
}

function createInvite() {
  api('/api/parents/invite', { method: 'POST', body: '{}' }).then(function(res) {
    if (res.ok) {
      showToast('Invite code generated (valid 15 min)');
      loadParents();
    } else {
      showToast(res.data.error || 'Could not create invite');
    }
  });
}

function cancelInvite() {
  api('/api/parents/invite/cancel', { method: 'POST', body: '{}' }).then(function() {
    loadParents();
    showToast('Invite canceled');
  });
}

function addParentDirect() {
  var name = el('addParentName').value.trim();
  var pwd = el('addParentPass').value;
  if (!name) {
    showToast('Enter a parent name');
    return;
  }
  if (pwd.length < 4) {
    showToast('Password must be at least 4 characters');
    return;
  }
  api('/api/parents/add', {
    method: 'POST',
    body: JSON.stringify({ name: name, password: pwd })
  }).then(function(res) {
    if (res.ok) {
      el('addParentName').value = '';
      el('addParentPass').value = '';
      showToast(name + ' added as a parent!');
      loadParents();
    } else {
      showToast(res.data.error || 'Could not add parent');
    }
  });
}

function removeParent(id, name) {
  if (!confirm('Remove ' + name + ' from parent access?')) return;
  api('/api/parents/remove', {
    method: 'POST',
    body: JSON.stringify({ parentId: id })
  }).then(function(res) {
    if (res.ok) {
      showToast('Removed ' + name);
      if (id === currentParentId) {
        logout();
      } else {
        loadParents();
      }
    } else {
      showToast(res.data.error || 'Cannot remove parent');
    }
  });
}

function renderLogs(logs) {
  var box = el('logsList');
  if (!logs.length) {
    box.innerHTML = '<div class="muted">No events recorded yet.</div>';
    return;
  }
  var colorMap = {
    lock: '#f43f5e', grant: '#10b981', request: '#f59e0b',
    warning: '#fbbf24', settings: '#a78bfa', info: '#38bdf8'
  };
  var html = '';
  for (var i = 0; i < logs.length; i++) {
    var l = logs[i];
    var timeStr = new Date(l.ts).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' });
    var col = colorMap[l.type] || '#38bdf8';
    html += '<div class="log-item"><div class="log-dot" style="background:' + col + '"></div>' +
      '<div><div>' + escapeHtml(l.message) + '</div><div class="log-time">' + timeStr + '</div></div></div>';
  }
  box.innerHTML = html;
}

function escapeHtml(s) {
  return String(s).replace(/[&<>"']/g, function(c) {
    return ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[c];
  });
}

function doAction(action, msg) {
  api('/api/action', {
    method: 'POST',
    body: JSON.stringify({ action: action })
  }).then(function(res) {
    if (res.ok) {
      showToast(msg);
      refreshStatus();
    } else {
      showToast(res.data.error || 'Action failed');
    }
  });
}

function loadApps() {
  api('/api/apps').then(function(res) {
    if (!res.ok) return;
    var apps = res.data.apps || [];
    if (!apps.length) {
      el('appsList').innerHTML = '<div class="muted">No launchable apps found.</div>';
      return;
    }
    var html = '';
    for (var i = 0; i < apps.length; i++) {
      var a = apps[i];
      var badge = a.isYouTube ? '<span class="badge-yt">YouTube</span>' : '';
      html += '<div class="app-row">' +
        '<div class="app-info"><div class="app-name">' + escapeHtml(a.label) + badge + '</div>' +
        '<div class="app-pkg">' + escapeHtml(a.packageName) + '</div></div>' +
        '<label class="switch"><input type="checkbox" class="app-chk" data-pkg="' + escapeHtml(a.packageName) + '"' +
        (a.isMonitored ? ' checked' : '') + '><span class="slider"></span></label></div>';
    }
    el('appsList').innerHTML = html;
  });
}

function saveApps() {
  var checks = document.querySelectorAll('.app-chk');
  var pkgs = [];
  for (var i = 0; i < checks.length; i++) {
    if (checks[i].checked) pkgs.push(checks[i].getAttribute('data-pkg'));
  }
  api('/api/apps', {
    method: 'POST',
    body: JSON.stringify({ packages: pkgs })
  }).then(function(res) {
    if (res.ok) {
      showToast('Saved ' + pkgs.length + ' monitored app(s)');
      refreshStatus();
    } else {
      showToast(res.data.error || 'Failed to save apps');
    }
  });
}

function setLimitVal(mins) {
  el('inpLimit').value = mins;
  var chips = document.querySelectorAll('#limitChips .chip');
  for (var i = 0; i < chips.length; i++) {
    chips[i].classList.toggle('active', chips[i].textContent === (mins + 'm'));
  }
}

el('chkDailyCap').addEventListener('change', function() {
  el('dailyCapBox').classList.toggle('hidden', !this.checked);
});
el('chkBedtime').addEventListener('change', function() {
  el('bedtimeBox').classList.toggle('hidden', !this.checked);
});

function saveSettings() {
  var payload = {
    sessionLimitMinutes: parseInt(el('inpLimit').value, 10) || 60,
    warningMinutes: parseInt(el('inpWarn').value, 10) || 0,
    dailyCapEnabled: el('chkDailyCap').checked,
    dailyCapMinutes: parseInt(el('inpDailyCap').value, 10) || 180,
    bedtimeEnabled: el('chkBedtime').checked,
    bedtimeStart: el('inpBedStart').value || '20:30',
    bedtimeEnd: el('inpBedEnd').value || '07:00',
    protectSettings: el('chkProtectSettings').checked
  };
  api('/api/settings', {
    method: 'POST',
    body: JSON.stringify(payload)
  }).then(function(res) {
    if (res.ok) {
      showToast('Limits & schedule saved');
      refreshStatus();
    } else {
      showToast(res.data.error || 'Save failed');
    }
  });
}

function changePassword() {
  var cur = el('inpOldPwd').value;
  var nxt = el('inpNewPwd').value;
  if (nxt.length < 4) {
    showToast('New password must be at least 4 characters');
    return;
  }
  api('/api/change-password', {
    method: 'POST',
    body: JSON.stringify({ currentPassword: cur, newPassword: nxt })
  }).then(function(res) {
    if (res.ok) {
      el('inpOldPwd').value = '';
      el('inpNewPwd').value = '';
      showToast('Password updated');
    } else {
      showToast(res.data.error || 'Incorrect current password');
    }
  });
}

function unpairDevice() {
  if (!confirm('Unpair all parent phones? A new 6-digit setup code will appear on the TV screen.')) return;
  api('/api/unpair', { method: 'POST', body: '{}' }).then(function(res) {
    if (res.ok) {
      clearInterval(pollTimer);
      csrfToken = '';
      currentParentId = '';
      currentParentName = '';
      limitsLoadedOnce = false;
      boot();
    }
  });
}

boot();
</script>
</body>
</html>
""".trimIndent()
}
