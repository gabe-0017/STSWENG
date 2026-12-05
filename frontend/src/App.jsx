import React, { useEffect, useRef, useState } from "react";
import { QRCodeSVG } from "qrcode.react";
import {
  ArrowRight,
  BadgeCheck,
  Building2,
  Camera,
  CheckCircle2,
  ChevronDown,
  ClipboardList,
  FileCheck2,
  HeartHandshake,
  Home,
  Keyboard,
  LockKeyhole,
  LogIn,
  Menu,
  QrCode,
  ShieldCheck,
  Store,
  Upload,
  Users,
  WalletCards,
  X,
} from "lucide-react";
import { api, saveSession, clearSession, getSession } from "./api";

/* ==========================================================================
   Data
   ========================================================================== */

const roles = [
  {
    id: "citizen",
    label: "Citizen",
    icon: Users,
    description: "Manage your Senior Citizen and PWD registrations and digital IDs.",
  },
  {
    id: "lgu",
    label: "LGU / OSCA Staff",
    icon: Building2,
    description: "Review and verify SC and PWD applications.",
  },
  {
    id: "establishment",
    label: "Establishment",
    icon: Store,
    description: "Verify SC and PWD IDs and record eligible benefits.",
  },
  {
    id: "government",
    label: "Government Agency",
    icon: ShieldCheck,
    description: "Monitor registry activity and benefit claims.",
  },
];

const ROLE_MAP = {
  // One CITIZEN role covers both Senior Citizen and PWD registrants. The dashboard view
  // (senior vs PWD) will later be chosen from the registration type, not from the role.
  CITIZEN: "citizen",
  LGU_STAFF: "lgu",
  ESTABLISHMENT: "establishment",
  GOV_ADMIN: "government",
};

/* ==========================================================================
   App shell
   ========================================================================== */

/* Pages live in the URL hash (#/login, #/register, #/dashboard) so the browser's
   Back and Forward buttons work. The server never sees the hash, so no server
   routing is needed. */
const PAGES = ["home", "login", "register", "dashboard", "forgot-password", "reset-password", "request-access"];

function pageFromHash() {
  // "#/reset-password?token=..." -> "reset-password" (the part after "?" is read by the page itself)
  const name = window.location.hash.replace(/^#\/?/, "").split("?")[0];
  return PAGES.includes(name) ? name : "home";
}

const DESKTOP_SCALES = [1, 1.15, 1.3, 1.5];
// Phones start a little smaller (the site felt cramped); A+ still goes up to 1.3 for poor eyesight.
const PHONE_SCALES = [0.88, 1, 1.15, 1.3];
const PHONE_QUERY = "(max-width: 620px)";

function useIsPhone() {
  const [phone, setPhone] = useState(() => window.matchMedia(PHONE_QUERY).matches);
  useEffect(() => {
    const mq = window.matchMedia(PHONE_QUERY);
    const onChange = () => setPhone(mq.matches);
    mq.addEventListener("change", onChange);
    return () => mq.removeEventListener("change", onChange);
  }, []);
  return phone;
}

/* Floating "A- A+" control: zooms the whole site and remembers the choice. */
function TextSizeControl() {
  const TEXT_SCALES = useIsPhone() ? PHONE_SCALES : DESKTOP_SCALES;
  const [level, setLevel] = useState(() => {
    try {
      const saved = Number(localStorage.getItem("ccid:textLevel"));
      return saved >= 0 && saved < DESKTOP_SCALES.length ? saved : 0;
    } catch {
      return 0;
    }
  });

  useEffect(() => {
    document.documentElement.style.zoom = TEXT_SCALES[level];
    try {
      localStorage.setItem("ccid:textLevel", String(level));
    } catch {
      /* storage unavailable: the choice just won't be remembered */
    }
  }, [level, TEXT_SCALES]);

  return (
    <div className="text-size" role="group" aria-label="Text size">
      <button
        onClick={() => setLevel((l) => Math.max(0, l - 1))}
        disabled={level === 0}
        aria-label="Make text smaller"
      >
        A<span>-</span>
      </button>
      <button
        onClick={() => setLevel((l) => Math.min(TEXT_SCALES.length - 1, l + 1))}
        disabled={level === TEXT_SCALES.length - 1}
        aria-label="Make text larger"
      >
        A<span>+</span>
      </button>
    </div>
  );
}

function App() {
  const [routePage, setRoutePage] = useState(pageFromHash);
  // The dashboard needs a login: without a session, show the login page instead.
  const page = routePage === "dashboard" && !getSession() ? "login" : routePage;
  const pendingSection = useRef(null);

  // replace = true swaps the current history entry instead of adding one. Logging in and out use it,
  // so Back/Forward never walk through the login page or a dashboard that is no longer yours.
  function setPage(next, replace = false) {
    const hash = next === "home" ? "#/" : `#/${next}`;
    if (window.location.hash === hash || (next === "home" && !window.location.hash)) {
      setRoutePage(next);
    } else if (replace) {
      window.location.replace(hash);
    } else {
      window.location.hash = hash;
    }
  }

  useEffect(() => {
    const onHashChange = () => setRoutePage(pageFromHash());
    window.addEventListener("hashchange", onHashChange);
    return () => window.removeEventListener("hashchange", onHashChange);
  }, []);

  // Keep the address bar honest: no session means no dashboard, and a logged-in user has no use for
  // the login page (Back from the dashboard used to land there).
  useEffect(() => {
    if (routePage === "dashboard" && !getSession()) setPage("login", true);
    if (routePage === "login" && getSession()) setPage("dashboard", true);
  }, [routePage]);

  // If the browser restores an old dashboard from its back/forward cache after logout, reload it.
  useEffect(() => {
    const onShow = (e) => {
      if (e.persisted && !getSession() && window.location.hash.includes("dashboard")) window.location.reload();
    };
    window.addEventListener("pageshow", onShow);
    return () => window.removeEventListener("pageshow", onShow);
  }, []);

  // Every page change starts at the top, unless a section link asked for a section.
  useEffect(() => {
    const section = pendingSection.current;
    pendingSection.current = null;
    if (section) {
      document.getElementById(section)?.scrollIntoView();
    } else {
      window.scrollTo(0, 0);
    }
  }, [page]);

  function goHome() {
    setMobileMenu(false);
    if (page === "home") window.scrollTo({ top: 0, behavior: "smooth" });
    else setPage("home");
  }

  function goSection(id) {
    setMobileMenu(false);
    if (page === "home") {
      document.getElementById(id)?.scrollIntoView({ behavior: "smooth" });
    } else {
      pendingSection.current = id;
      setPage("home");
    }
  }

  const [role, setRole] = useState(() => ROLE_MAP[getSession()?.role] ?? "citizen");
  const [mobileMenu, setMobileMenu] = useState(false);
  const [notice, setNotice] = useState("");
  const [loginMessage, setLoginMessage] = useState("");

  function openLogin(selectedRole = role) {
    setRole(selectedRole);
    setNotice("");
    setPage("login");
    setMobileMenu(false);
  }

  async function handleLogin(email, password) {
    const session = await api("/auth/login", {
      method: "POST", body: { email, password }, auth: false,
    });
    saveSession(session);
    setLoginMessage("");
    setRole(ROLE_MAP[session.role]);
    setPage("dashboard", true);
  }

  function logout() {
    clearSession();
    setPage("home", true);
  }

  // The server said 401 or the token ran out: send the person to the login page with an explanation.
  useEffect(() => {
    function onExpired() {
      clearSession();
      setLoginMessage("Your session ended for your safety. Please log in again.");
      setPage("login", true);
    }
    window.addEventListener("ccid:logout", onExpired);
    return () => window.removeEventListener("ccid:logout", onExpired);
  }, []);

  // Log out by itself when the token runs out, even if the person just left the tab open.
  useEffect(() => {
    if (page !== "dashboard") return undefined;
    const expiresAt = getSession()?.expiresAt;
    if (!expiresAt) return undefined;
    const ms = new Date(expiresAt).getTime() - Date.now();
    const timer = setTimeout(() => window.dispatchEvent(new Event("ccid:logout")), Math.min(Math.max(ms, 0), 2 ** 31 - 1)); // setTimeout cannot take longer than ~24 days
    return () => clearTimeout(timer);
  }, [page]);

  return (
    <div className="app-shell">
      <TextSizeControl />
      {page !== "dashboard" && (
      <header className="topbar">
        <button
          className="brand"
          onClick={goHome}
          aria-label="CivicCareID home"
        >
          <span className="brand-mark logo-text">CC</span>
          <span>
            <strong>CivicCareID</strong>
            <small>PHILIPPINES</small>
          </span>
        </button>

        <button
          className="mobile-toggle"
          onClick={() => setMobileMenu(!mobileMenu)}
          aria-label="Toggle menu"
        >
          {mobileMenu ? <X /> : <Menu />}
        </button>

        <nav className={mobileMenu ? "nav-links open" : "nav-links"}>
          <button onClick={goHome}>Home</button>
          <button onClick={() => goSection("how-it-works")}>How it works</button>
          <button onClick={() => goSection("about")}>About</button>
          {getSession() ? (
            <button
              className="nav-login"
              onClick={() => { setMobileMenu(false); setPage("dashboard"); }}
            >
              My dashboard <ArrowRight size={16} />
            </button>
          ) : (
            <>
              <button
                className="nav-signup"
                onClick={() => { setMobileMenu(false); setPage("register"); }}
              >
                Sign up
              </button>
              <button
                className="nav-login"
                onClick={() => { setMobileMenu(false); openLogin(); }}
              >
                Log in <ArrowRight size={16} />
              </button>
            </>
          )}
        </nav>
      </header>
      )}

      {page === "home" && (
        <HomePage openLogin={openLogin} setPage={setPage} />
      )}
      {page === "login" && (
        <LoginPage
          handleLogin={handleLogin}
          setPage={setPage}
          message={loginMessage}
        />
      )}
      {page === "forgot-password" && <ForgotPasswordPage setPage={setPage} />}
      {page === "reset-password" && <ResetPasswordPage setPage={setPage} />}
      {page === "request-access" && <RequestAccessPage setPage={setPage} />}
      {page === "register" && (
        <RegisterPage
          setPage={setPage}
          onRegistered={() => {
            setRole("citizen");
            setPage("dashboard", true);
          }}
        />
      )}
      {page === "dashboard" && (
        <Dashboard
          role={role}
          setPage={setPage}
          logout={logout}
          notice={notice}
          setNotice={setNotice}
        />
      )}

      <footer className="footer">
        <div className="footer-brand">
          <span className="brand-mark small logo-text">CC</span>
          <strong>CivicCareID PH</strong>
        </div>
        
        <span>© 2026 CivicCareID PH · Group 19 · Academic prototype, all data is synthetic</span>
      </footer>
    </div>
  );
}

/* ==========================================================================
   Home page
   ========================================================================== */

const portals = [
  {
    key: "citizen",
    icon: Users,
    title: "Senior Citizens & PWD",
    text: "Apply for your Senior Citizen or PWD ID and keep your digital ID with you.",
    link: "Register or log in",
    target: "register",
  },
  {
    key: "lgu",
    icon: Building2,
    title: "LGU / OSCA Staff",
    text: "Review, approve or reject Senior Citizen and PWD applications.",
    link: "Staff log in",
    target: "login",
  },
  {
    key: "establishment",
    icon: Store,
    title: "Establishments",
    text: "Check that an ID is valid and record the discounts you give.",
    link: "Establishment log in",
    target: "login",
  },
  {
    key: "government",
    icon: ShieldCheck,
    title: "Government Agencies",
    text: "Oversee the registry and review tax relief claims.",
    link: "Agency log in",
    target: "login",
  },
];

function HomePage({ openLogin, setPage }) {
  return (
    <main>
      {/* Hero */}
      <section className="hero">
        <div className="hero-copy">
          <div className="eyebrow">
            <span className="eyebrow-dot" /> A MORE CONNECTED WAY TO VERIFY
          </div>

          <h1>
            One platform.
            <br />
            <span>Two communities.</span>
            <br />
            Easier verification.
          </h1>

          <p className="hero-description">
            A unified digital platform designed to simplify Senior Citizen
            and PWD registration, ID verification, and benefits validation
            through a more secure and accessible process.
          </p>

          <div className="hero-actions">
            <button className="button primary" onClick={() => setPage("register")}>
              Register now <ArrowRight size={17} />
            </button>
            <button className="button secondary" onClick={() => openLogin()}>
              Log in
            </button>
          </div>

          <div className="hero-trust">
            <ShieldCheck size={17} />
            <span>Designed around verification, privacy, and accountability</span>
          </div>
        </div>

        <div className="hero-visual">
          <div className="visual-glow" />

          <div className="id-card">
            <div className="id-card-top">
              <div className="mini-seal">SC</div>
              <div>
                <b>REPUBLIC OF THE PHILIPPINES</b>
                <small>SENIOR CITIZEN IDENTIFICATION / PWD IDENTIFICATION</small>
              </div>
              <BadgeCheck className="verified-icon" size={22} />
            </div>

            <div className="id-card-content">
              <div className="avatar-placeholder">
                <Users size={33} />
              </div>
              <div className="id-details">
                <small>SAMPLE CARDHOLDER</small>
                <b>Juan Dela Cruz</b>
                <span>Senior Citizen ID</span>
                <strong>SC-0000-0001</strong>
              </div>
            </div>

            <div className="id-card-bottom">
              <span>SAMPLE · THIS IS NOT A VALID ID</span>
              <div className="fake-qr">
                <QrCode size={43} />
              </div>
            </div>
          </div>

          <div className="floating-check">
            <CheckCircle2 size={18} />
            <span>
              <b>Verification ready</b>
              <small>Instant ID number lookup</small>
            </span>
          </div>

          <div className="floating-lock">
            <LockKeyhole size={18} />
            <span>Privacy-conscious design</span>
          </div>
        </div>
      </section>

      {/* Stats strip */}
      <section className="stats-strip">
        <div>
          <strong>SC + PWD</strong>
          <span>one registry for both ID types</span>
        </div>
        <div>
          <strong>1 ID</strong>
          <span>same format nationwide</span>
        </div>
        <div>
          <strong>Instant</strong>
          <span>checks at the counter</span>
        </div>
        <div>
          <strong>Private</strong>
          <span>shops only see what they need</span>
        </div>
      </section>

      {/* How it works */}
      <section className="section" id="how-it-works">
        <div className="section-heading">
          <span className="eyebrow">HOW IT WORKS</span>
          <h2>A simpler process for everyone.</h2>
          <p>
            CivicCareID PH connects individuals and organizations involved
            in Senior Citizen and PWD services through one platform.
          </p>
        </div>

        <div className="steps-grid">
          <Step
            number="01"
            icon={ClipboardList}
            title="Register once"
            text="Submit your Senior Citizen or PWD application with the required information and supporting documents."
          />
          <Step
            number="02"
            icon={FileCheck2}
            title="Get verified"
            text="Authorized personnel review the application and supporting documents before approval."
          />
          <Step
            number="03"
            icon={WalletCards}
            title="Receive your ID"
            text="Approved applicants receive their digital SC or PWD ID with a unique ID number."
          />
          <Step
            number="04"
            icon={QrCode}
            title="Verify and record"
            text="Participating establishments verify IDs and record eligible benefits."
          />
        </div>
      </section>

      {/* Portals */}
      <section className="portal-section" id="about">
        <div className="section-heading left">
          <span className="eyebrow">ONE PLATFORM, DIFFERENT PORTALS</span>
          <h2>Designed for every participant.</h2>
          <p>Everyone sees only the tools that belong to their role.</p>
        </div>

        <div className="portal-grid">
          {portals.map((item) => (
            <button
              className="portal-card"
              key={item.key}
              onClick={() => setPage(item.target)}
            >
              <span className="portal-icon">
                <item.icon size={22} />
              </span>
              <b>{item.title}</b>
              <p>{item.text}</p>
              <span className="portal-link">
                {item.link} <ArrowRight size={15} />
              </span>
            </button>
          ))}
        </div>
      </section>

      {/* Call to action */}
      <section className="cta">
        <div>
          <span className="eyebrow light">GET STARTED</span>
          <h2>
            Register once.
            <br />
            Use your ID anywhere.
          </h2>
          <p>Create an account to apply, or log in to continue.</p>
        </div>
        <div className="cta-actions">
          <button className="button white" onClick={() => setPage("register")}>
            Register now <ArrowRight size={17} />
          </button>
          <button className="button outline-light" onClick={() => openLogin()}>
            Log in
          </button>
        </div>
      </section>
    </main>
  );
}

function Step({ number, icon: Icon, title, text }) {
  return (
    <div className="step-card">
      <span className="step-number">{number}</span>
      <div className="step-icon">
        <Icon size={23} />
      </div>
      <h3>{title}</h3>
      <p>{text}</p>
    </div>
  );
}

/* ==========================================================================
   Login page
   ========================================================================== */

function LoginPage({ handleLogin, setPage, message }) {
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [formError, setFormError] = useState("");
  const [loading, setLoading] = useState(false);

  async function submit() {
    setFormError("");
    setLoading(true);
    try {
      await handleLogin(email, password);
    } catch (err) {
      setFormError(err.message);
      setLoading(false);
    }
  }
  return (
    <main className="auth-layout">
      <div className="auth-aside">
        <div className="auth-aside-content">
          <span className="eyebrow light">WELCOME TO CIVICCAREID</span>
          <h1>
            One platform.
            <br />
            A more connected
            <br />
            community.
          </h1>
          <p>
            Log in to manage your registration, review applications or verify
            IDs. You will see the tools that match your account.
          </p>
          <div className="auth-points">
            <span>
              <ShieldCheck size={17} /> Role-based access
            </span>
            <span>
              <LockKeyhole size={17} /> Privacy-conscious records
            </span>
            <span>
              <HeartHandshake size={17} /> Built for accessibility
            </span>
          </div>
        </div>
      </div>

      <div className="auth-main">
        <form className="auth-form" onSubmit={(e) => { e.preventDefault(); submit(); }}>
          <button type="button" className="back-link" onClick={() => setPage("home")}>
            ← Back to home
          </button>

          <span className="eyebrow">ACCOUNT ACCESS</span>
          <h2>Log in to your portal</h2>
          <p className="muted">Enter your email and password to continue.</p>

          <label className="field-label" htmlFor="email">
            Email address
          </label>
          <input
            id="email"
            type="email"
            required
            autoComplete="email"
            placeholder="name@example.com"
            value={email}
            onChange={(e) => setEmail(e.target.value)}
          />

          <label className="field-label" htmlFor="password">
            Password
          </label>
          <input
            id="password"
            type="password"
            required
            autoComplete="current-password"
            placeholder="Enter your password"
            value={password}
            onChange={(e) => setPassword(e.target.value)}
          />

          {message && !formError && <p className="form-ok" role="status">{message}</p>}
          {formError && (
            <p className="form-error" role="alert">{formError}</p>
          )}

          <button
            className="button primary full"
            type="submit"
            disabled={loading}
          >
            {loading ? "Logging in… (the server may be waking up)" : "Log in"}{" "}
            <ArrowRight size={17} />
          </button>


          <div className="auth-forgot">
            <button type="button" className="link-button" onClick={() => setPage("forgot-password")}>
              Forgot password?
            </button>
          </div>

          <div className="auth-bottom">
            Don't have an account?{" "}
            <button type="button" onClick={() => setPage("register")}>
              Sign up
            </button>
          </div>
          <div className="auth-bottom">
            Working for an LGU or running a shop?{" "}
            <button type="button" onClick={() => setPage("request-access")}>
              Request access
            </button>
          </div>
        </form>
      </div>
    </main>
  );
}


/* ==========================================================================
   Forgot / reset password
   ========================================================================== */

function ForgotPasswordPage({ setPage }) {
  const [email, setEmail] = useState("");
  const [sent, setSent] = useState(false);
  const [formError, setFormError] = useState("");
  const [loading, setLoading] = useState(false);

  async function submit() {
    setFormError("");
    setLoading(true);
    try {
      await api("/auth/forgot-password", { method: "POST", body: { email }, auth: false });
      setSent(true);
    } catch (err) {
      setFormError(err.message);
    } finally {
      setLoading(false);
    }
  }

  return (
    <main className="auth-layout single">
      <div className="auth-main">
        <form className="auth-form" onSubmit={(e) => { e.preventDefault(); submit(); }}>
          <button type="button" className="back-link" onClick={() => setPage("login")}>
            ← Back to log in
          </button>
          <h2>Forgot your password?</h2>
          {sent ? (
            <p className="form-ok" role="status">
              If an account exists for <strong>{email}</strong>, we sent a link to reset the password.
              The link works once and expires in 30 minutes. Check your spam folder too.
            </p>
          ) : (
            <>
              <p className="muted">Enter the email you signed up with. We will send you a link to choose a new password.</p>
              <label className="field-label" htmlFor="forgot-email">Email</label>
              <input
                id="forgot-email"
                type="email"
                required
                autoComplete="email"
                placeholder="name@example.com"
                value={email}
                onChange={(e) => setEmail(e.target.value)}
              />
              {formError && <p className="form-error" role="alert">{formError}</p>}
              <button className="button primary full" type="submit" disabled={loading}>
                {loading ? "Sending…" : "Send reset link"} <ArrowRight size={17} />
              </button>
            </>
          )}
        </form>
      </div>
    </main>
  );
}

function ResetPasswordPage({ setPage }) {
  const token = new URLSearchParams(window.location.hash.split("?")[1] ?? "").get("token") ?? "";
  const [password, setPassword] = useState("");
  const [confirm, setConfirm] = useState("");
  const [done, setDone] = useState(false);
  const [formError, setFormError] = useState("");
  const [loading, setLoading] = useState(false);

  async function submit() {
    setFormError("");
    if (password.length < 8) return setFormError("Use at least 8 characters.");
    if (password !== confirm) return setFormError("The two passwords do not match.");
    setLoading(true);
    try {
      await api("/auth/reset-password", {
        method: "POST", body: { token, newPassword: password }, auth: false,
      });
      setDone(true);
    } catch (err) {
      setFormError(err.message);
    } finally {
      setLoading(false);
    }
  }

  return (
    <main className="auth-layout single">
      <div className="auth-main">
        <form className="auth-form" onSubmit={(e) => { e.preventDefault(); submit(); }}>
          <h2>Choose a new password</h2>
          {done ? (
            <>
              <p className="form-ok" role="status">Your password has been changed.</p>
              <button className="button primary full" type="button" onClick={() => setPage("login")}>
                Go to log in <ArrowRight size={17} />
              </button>
            </>
          ) : !token ? (
            <>
              <p className="form-error" role="alert">This link is incomplete. Please request a new one.</p>
              <button className="button primary full" type="button" onClick={() => setPage("forgot-password")}>
                Request a new link
              </button>
            </>
          ) : (
            <>
              <label className="field-label" htmlFor="new-password">New password</label>
              <input id="new-password" type="password" required minLength={8} maxLength={72}
                autoComplete="new-password" placeholder="At least 8 characters"
                value={password} onChange={(e) => setPassword(e.target.value)} />
              <label className="field-label" htmlFor="confirm-password">Type it again</label>
              <input id="confirm-password" type="password" required maxLength={72}
                autoComplete="new-password" value={confirm}
                onChange={(e) => setConfirm(e.target.value)} />
              {formError && <p className="form-error" role="alert">{formError}</p>}
              <button className="button primary full" type="submit" disabled={loading}>
                {loading ? "Saving…" : "Save new password"} <ArrowRight size={17} />
              </button>
              <div className="auth-bottom">
                Link expired?{" "}
                <button type="button" onClick={() => setPage("forgot-password")}>Request a new one</button>
              </div>
            </>
          )}
        </form>
      </div>
    </main>
  );
}


/* ==========================================================================
   Request access (LGU staff and establishments) and the admin queue for it
   ========================================================================== */

const ACCESS_ROLES = [
  ["LGU_STAFF", "LGU / OSCA staff"],
  ["ESTABLISHMENT", "Shop or establishment"],
];
const ACCESS_ROLE_LABEL = Object.fromEntries(ACCESS_ROLES);

function RequestAccessPage({ setPage }) {
  const [role, setRole] = useState("ESTABLISHMENT");
  const [form, setForm] = useState({ fullName: "", details: "", email: "", password: "", confirm: "" });
  const [done, setDone] = useState(false);
  const [formError, setFormError] = useState("");
  const [loading, setLoading] = useState(false);
  const isShop = role === "ESTABLISHMENT";

  const update = (name) => (e) => setForm({ ...form, [name]: e.target.value });

  async function submit() {
    setFormError("");
    if (form.password !== form.confirm) return setFormError("The two passwords do not match.");
    setLoading(true);
    try {
      await api("/auth/access-request", {
        method: "POST", auth: false,
        body: { email: form.email, password: form.password, fullName: form.fullName, role, details: form.details },
      });
      setDone(true);
    } catch (err) {
      setFormError(err.message);
    } finally {
      setLoading(false);
    }
  }

  return (
    <main className="auth-layout single">
      <div className="auth-main">
        <form className="auth-form" onSubmit={(e) => { e.preventDefault(); submit(); }}>
          <button type="button" className="back-link" onClick={() => setPage("login")}>← Back to log in</button>
          <h2>Request access</h2>
          {done ? (
            <>
              <p className="form-ok" role="status">
                Request received. A government admin will review it. Log in with the email and password
                you just chose once it is approved. If you try earlier, the login page will tell you where it stands.
              </p>
              <button className="button primary full" type="button" onClick={() => setPage("login")}>
                Back to log in <ArrowRight size={17} />
              </button>
            </>
          ) : (
            <>
              <p className="muted">
                For LGU staff and shop owners. Senior Citizens and PWDs do not need this: they can sign up directly.
              </p>
              <label className="field-label">I am</label>
              <div className="role-options">
                {ACCESS_ROLES.map(([value, label]) => (
                  <button key={value} type="button"
                    className={role === value ? "role-option selected" : "role-option"}
                    onClick={() => setRole(value)}>
                    {value === "LGU_STAFF" ? <ClipboardList size={19} /> : <Store size={19} />}
                    <span>{label}</span>
                    {role === value && <CheckCircle2 size={17} />}
                  </button>
                ))}
              </div>

              <label className="field-label" htmlFor="ra-name">{isShop ? "Shop or business name" : "Office name"}</label>
              <input id="ra-name" required maxLength={200} value={form.fullName} onChange={update("fullName")}
                placeholder={isShop ? "e.g. Mercury Botika" : "e.g. Quezon City OSCA"} />

              <label className="field-label" htmlFor="ra-details">{isShop ? "Business address" : "Office address and LGU"}</label>
              <input id="ra-details" required maxLength={300} value={form.details} onChange={update("details")}
                placeholder="Street, city" />

              <label className="field-label" htmlFor="ra-email">Email</label>
              <input id="ra-email" type="email" required autoComplete="email" maxLength={254}
                value={form.email} onChange={update("email")} placeholder="name@example.com" />

              <label className="field-label" htmlFor="ra-password">Choose a password</label>
              <input id="ra-password" type="password" required minLength={8} maxLength={72}
                autoComplete="new-password" placeholder="At least 8 characters"
                value={form.password} onChange={update("password")} />
              <label className="field-label" htmlFor="ra-confirm">Type it again</label>
              <input id="ra-confirm" type="password" required maxLength={72} autoComplete="new-password"
                value={form.confirm} onChange={update("confirm")} />

              {formError && <p className="form-error" role="alert">{formError}</p>}
              <button className="button primary full" type="submit" disabled={loading}>
                {loading ? "Sending…" : "Send request"} <ArrowRight size={17} />
              </button>
              <p className="table-footnote">
                Demo environment: use made-up details only. A government admin must approve your request before you can log in.
              </p>
            </>
          )}
        </form>
      </div>
    </main>
  );
}

const ACCESS_FILTERS = [
  ["PENDING", "Pending"],
  ["APPROVED", "Approved"],
  ["REJECTED", "Not approved"],
  ["ALL", "All"],
];

function AdminAccess() {
  const [filter, setFilter] = useState("PENDING");
  const [page, setPage] = useState(0);
  const [data, setData] = useState(null);
  const [error, setError] = useState("");
  const [open, setOpen] = useState(null);
  const [flash, setFlash] = useState("");

  function load() {
    setError("");
    const params = new URLSearchParams({ page, size: 10 });
    if (filter !== "ALL") params.set("status", filter);
    api(`/admin/access-requests?${params}`).then(setData).catch((err) => setError(err.message));
  }
  useEffect(load, [filter, page]);

  return (
    <div className="content-card">
      <span className="eyebrow">ACCOUNT REQUESTS</span>
      <h2>Access requests</h2>
      <p className="muted">
        LGU offices and shops ask for an account here. Approving creates their login straight away.
        Check that the name and address look real before you approve.
      </p>

      <div className="filter-chips" role="group" aria-label="Filter by status">
        {ACCESS_FILTERS.map(([value, label]) => (
          <button key={value} className={filter === value ? "chip active" : "chip"}
            onClick={() => { setFilter(value); setPage(0); setFlash(""); }}>
            {label}
          </button>
        ))}
      </div>

      {flash && (
        <div className="demo-banner">
          <span><BadgeCheck size={17} /> {flash}</span>
          <button onClick={() => setFlash("")} aria-label="Dismiss">×</button>
        </div>
      )}
      {error && <p className="form-error" role="alert">{error}</p>}
      {!data && !error && <p className="muted">Loading requests…</p>}
      {data && data.content.length === 0 && (
        <p className="muted">{filter === "PENDING" ? "No requests are waiting." : "No requests match this filter."}</p>
      )}

      {data && data.content.length > 0 && (
        <div className="table-wrap">
          <table>
            <thead>
              <tr><th>Name</th><th>Type</th><th>Requested</th><th>Status</th><th>Action</th></tr>
            </thead>
            <tbody>
              {data.content.map((r) => (
                <tr key={r.id}>
                  <td data-label="Name"><b>{r.fullName}</b></td>
                  <td data-label="Type">{ACCESS_ROLE_LABEL[r.role] ?? r.role}</td>
                  <td data-label="Requested">{formatDate(r.createdAt)}</td>
                  <td data-label="Status"><StatusPill status={r.status === "PENDING" ? "SUBMITTED" : r.status} /></td>
                  <td>
                    <button className="table-action" onClick={() => setOpen(r)}>
                      {r.status === "PENDING" ? "Review" : "View"}
                    </button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}

      {data && data.totalPages > 1 && (
        <div className="pager">
          <button className="button secondary small" disabled={page === 0} onClick={() => setPage(page - 1)}>Previous</button>
          <span className="muted">Page {page + 1} of {data.totalPages}</span>
          <button className="button secondary small" disabled={page + 1 >= data.totalPages} onClick={() => setPage(page + 1)}>Next</button>
        </div>
      )}

      {open && (
        <AccessDialog
          request={open}
          onClose={() => setOpen(null)}
          onDone={(message) => { setOpen(null); setFlash(message); load(); }}
        />
      )}
    </div>
  );
}

function AccessDialog({ request, onClose, onDone }) {
  const [mode, setMode] = useState(null); // "reject" | null
  const [reason, setReason] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [confirmApprove, setConfirmApprove] = useState(false);

  useEffect(() => {
    const onKey = (e) => e.key === "Escape" && onClose();
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [onClose]);

  async function act(kind) {
    setBusy(true);
    setError("");
    try {
      await api(`/admin/access-requests/${request.id}/${kind}`, {
        method: "POST",
        body: kind === "approve" ? undefined : { reason: reason.trim() },
      });
      onDone(`${kind === "approve" ? "Approved" : "Declined"} the request from ${request.fullName}.`);
    } catch (err) {
      setError(err.message);
      setConfirmApprove(false);
      setBusy(false);
    }
  }

  return (
    <div className="modal-backdrop" onClick={onClose}>
      <div className="modal" role="dialog" aria-modal="true" aria-labelledby="access-title" onClick={(e) => e.stopPropagation()}>
        <div className="card-heading">
          <div>
            <span className="eyebrow">ACCESS REQUEST</span>
            <h2 id="access-title">{request.fullName}</h2>
          </div>
          <button className="icon-button" onClick={onClose} aria-label="Close"><X size={18} /></button>
        </div>
        <div className="detail-list">
          <div className="oversight-row"><span>Status</span><StatusPill status={request.status === "PENDING" ? "SUBMITTED" : request.status} /></div>
          <div className="oversight-row"><span>Account type</span><b>{ACCESS_ROLE_LABEL[request.role] ?? request.role}</b></div>
          <div className="oversight-row"><span>Email</span><b>{request.email}</b></div>
          <div className="oversight-row"><span>Address</span><b>{request.details}</b></div>
          <div className="oversight-row"><span>Requested</span><b>{formatDateTime(request.createdAt)}</b></div>
          {request.reviewedAt && <div className="oversight-row"><span>Decided</span><b>{formatDateTime(request.reviewedAt)}</b></div>}
          {request.reason && <div className="oversight-row"><span>Reason</span><b>{request.reason}</b></div>}
        </div>

        {mode === "reject" && (
          <div>
            <label className="field-label" htmlFor="access-reason">Reason for declining (the requester will see this)</label>
            <textarea id="access-reason" rows={3} maxLength={500} value={reason}
              onChange={(e) => setReason(e.target.value)} autoFocus />
          </div>
        )}
        {error && <p className="form-error" role="alert">{error}</p>}

        {confirmApprove && (
          <ConfirmDialog
            title={`Approve ${request.fullName}?`}
            confirmLabel="Yes, create account"
            busy={busy}
            onConfirm={() => act("approve")}
            onCancel={() => setConfirmApprove(false)}
          >
            <p>
              This creates a {ACCESS_ROLE_LABEL[request.role]} login for {request.email} right away.
              {request.role === "LGU_STAFF" ? " LGU staff can approve and reject ID applications." : " Shops can check IDs and record discounts."}
            </p>
          </ConfirmDialog>
        )}

        {request.status === "PENDING" && (
          <div className="btn-row">
            {!mode && (
              <>
                <button className="button primary" disabled={busy} onClick={() => setConfirmApprove(true)}>Approve</button>
                <button className="button danger" disabled={busy} onClick={() => setMode("reject")}>Decline…</button>
              </>
            )}
            {mode === "reject" && (
              <>
                <button className="button danger solid" disabled={busy || reason.trim() === ""} onClick={() => act("reject")}>
                  {busy ? "Saving..." : "Confirm decline"}
                </button>
                <button className="button secondary" disabled={busy} onClick={() => { setMode(null); setReason(""); setError(""); }}>Cancel</button>
              </>
            )}
          </div>
        )}
      </div>
    </div>
  );
}

/* ==========================================================================
   Register page
   ========================================================================== */


const CLASSIFICATIONS = [
  ["DEAF_OR_HARD_OF_HEARING", "Deaf or Hard of Hearing"],
  ["INTELLECTUAL", "Intellectual Disability"],
  ["LEARNING", "Learning Disability"],
  ["MENTAL", "Mental Disability"],
  ["PHYSICAL", "Physical Disability"],
  ["PSYCHOSOCIAL", "Psychosocial Disability"],
  ["SPEECH_AND_LANGUAGE", "Speech and Language Impairment"],
  ["VISUAL", "Visual Disability"],
  ["CANCER", "Cancer"],
  ["RARE_DISEASE", "Rare Disease"],
];

// Only the demo LGU exists for now. More offices can be added here later.
const LGU_OPTIONS = [["QC-OSCA", "Quezon City OSCA (demo)"]];

const EMPTY_FORM = {
  fullName: "",
  email: "",
  password: "",
  birthDate: "",
  address: "",
  contactNumber: "",
  govIdNumber: "",
  lguCode: LGU_OPTIONS[0][0],
  classification: "",
};

function RegisterPage({ setPage, onRegistered }) {
  const [registrationType, setRegistrationType] = useState("senior");
  const [form, setForm] = useState(EMPTY_FORM);
  const [formError, setFormError] = useState("");
  const [fieldErrors, setFieldErrors] = useState({});
  const [loading, setLoading] = useState(false);
  // Once the account exists, a retry (e.g. after a validation error) skips sign-up.
  const [accountReady, setAccountReady] = useState(
    () => getSession()?.role === "CITIZEN"
  );
  const loggedInCitizen = getSession()?.role === "CITIZEN";
  const [done, setDone] = useState(false);

  function update(name) {
    return (e) => setForm({ ...form, [name]: e.target.value });
  }

  const [confirmSubmit, setConfirmSubmit] = useState(false);

  function askSubmit(e) {
    e.preventDefault();
    setConfirmSubmit(true);
  }

  async function handleSubmit() {
    setConfirmSubmit(false);
    setFormError("");
    setFieldErrors({});
    setLoading(true);
    try {
      if (!accountReady) {
        await api("/auth/signup", {
          method: "POST", auth: false,
          body: { email: form.email, password: form.password, fullName: form.fullName },
        });
        setAccountReady(true);
        const session = await api("/auth/login", {
          method: "POST", auth: false,
          body: { email: form.email, password: form.password },
        });
        saveSession(session);
      }

      const isPwd = registrationType === "pwd";
      await api("/registrations", {
        method: "POST",
        body: {
          recordType: isPwd ? "PWD" : "SC",
          disabilityClassification: isPwd ? form.classification : null,
          fullName: form.fullName,
          birthDate: form.birthDate,
          address: form.address,
          contactNumber: form.contactNumber || null,
          govIdNumber: form.govIdNumber,
          lguCode: form.lguCode,
        },
      });
      setDone(true);
    } catch (err) {
      setFormError(err.message);
      setFieldErrors(err.fieldErrors ?? {});
    } finally {
      setLoading(false);
    }
  }

  function fieldError(name) {
    return fieldErrors[name] ? <small className="field-error">{fieldErrors[name]}</small> : null;
  }

  return (
    <main className="register-wrap">
      <button className="back-link" onClick={() => setPage("home")}>
        ← Back to home
      </button>

      <div className="register-card">
        <span className="eyebrow">SC / PWD REGISTRATION</span>
        <h2>{loggedInCitizen ? "Apply for an ID" : "Create a registration request"}</h2>
        <p className="muted">
          {loggedInCitizen
            ? "You are logged in. Choose the ID you want to apply for. Use the same government ID number as your other application."
            : "Select your registration type and enter your information below."}
        </p>

        {done ? (
          <div className="success-panel">
            <CheckCircle2 size={36} />
            <h3>Application submitted</h3>
            <p>
              Your account was created and your application is waiting for review
              by your local office. You are now logged in.
            </p>
            <button
              className="button primary"
              onClick={() => onRegistered()}
            >
              Go to my dashboard
            </button>
          </div>
        ) : (
          <form onSubmit={askSubmit}>
            <label className="field-label">Registration type</label>

            <div className="role-options">
              <button
                type="button"
                className={registrationType === "senior" ? "role-option selected" : "role-option"}
                onClick={() => setRegistrationType("senior")}
              >
                <Users size={19} />
                <span>Senior Citizen</span>
                {registrationType === "senior" && <CheckCircle2 size={17} />}
              </button>

              <button
                type="button"
                className={registrationType === "pwd" ? "role-option selected" : "role-option"}
                onClick={() => setRegistrationType("pwd")}
              >
                <HeartHandshake size={19} />
                <span>Person with Disability</span>
                {registrationType === "pwd" && <CheckCircle2 size={17} />}
              </button>
            </div>

            <div className="form-grid">
              <div className="span-two">
                <label className="field-label">Full name</label>
                <input required value={form.fullName} onChange={update("fullName")}
                  placeholder="e.g. Juan Santos Dela Cruz" />
                {fieldError("fullName")}
              </div>

              <div>
                <label className="field-label">Date of birth</label>
                <input required type="date" value={form.birthDate} onChange={update("birthDate")} />
                {fieldError("birthDate")}
              </div>

              <div>
                <label className="field-label">Government ID number</label>
                <input required value={form.govIdNumber} onChange={update("govIdNumber")}
                  placeholder="e.g. PhilSys or UMID number" />
                {fieldError("govIdNumber")}
              </div>

              <div className="span-two">
                <label className="field-label">Home address</label>
                <input required value={form.address} onChange={update("address")}
                  placeholder="House no., street, barangay, city" />
                {fieldError("address")}
              </div>

              <div>
                <label className="field-label">Contact number (optional)</label>
                <input value={form.contactNumber} onChange={update("contactNumber")}
                  placeholder="09XX XXX XXXX" />
                {fieldError("contactNumber")}
              </div>

              <div>
                <label className="field-label">Local office (LGU)</label>
                <select required value={form.lguCode} onChange={update("lguCode")}>
                  {LGU_OPTIONS.map(([code, label]) => (
                    <option key={code} value={code}>{label}</option>
                  ))}
                </select>
                {fieldError("lguCode")}
              </div>

              {registrationType === "pwd" && (
                <div className="span-two">
                  <label className="field-label">Disability classification</label>
                  <select required value={form.classification} onChange={update("classification")}>
                    <option value="" disabled>Select classification</option>
                    {CLASSIFICATIONS.map(([value, label]) => (
                      <option key={value} value={value}>{label}</option>
                    ))}
                  </select>
                  {fieldError("disabilityClassification")}
                </div>
              )}

              {!accountReady && (
                <>
                  <div>
                    <label className="field-label">Email address</label>
                    <input required type="email" value={form.email} onChange={update("email")}
                      placeholder="you@example.com" />
                    {fieldError("email")}
                  </div>

                  <div>
                    <label className="field-label">Password (8+ characters)</label>
                    <input required type="password" minLength={8} value={form.password}
                      onChange={update("password")} autoComplete="new-password" />
                    {fieldError("password")}
                  </div>
                </>
              )}
            </div>

            {formError && <p className="form-error" role="alert">{formError}</p>}

            <button className="button primary full" type="submit" disabled={loading}>
              {loading ? "Submitting..." : "Submit application"} <ArrowRight size={17} />
            </button>

            <p className="auth-bottom">
              Already have an account?{" "}
              <button type="button" onClick={() => setPage("login")}>Log in</button>
            </p>

            <p className="table-footnote">
              Demo environment: use made-up details only. Your government ID number is
              scrambled and never stored as typed.
            </p>
          
            {confirmSubmit && (
              <ConfirmDialog
                title="Submit your application?"
                confirmLabel="Yes, submit"
                onConfirm={handleSubmit}
                onCancel={() => setConfirmSubmit(false)}
              >
                <p>
                  Your local office will review a {registrationType === "pwd" ? "PWD" : "Senior Citizen"} ID
                  application for <b>{form.fullName || "you"}</b>. Please check that your name, birth date and
                  ID number are correct.
                </p>
              </ConfirmDialog>
            )}
          </form>
        )}
      </div>
    </main>
  );
}

/* ==========================================================================
   Dashboard
   ========================================================================== */

/* One "Are you sure?" box used everywhere, so every confirmation looks and behaves the same. */
function ConfirmDialog({ title, children, confirmLabel = "Confirm", danger = false, busy = false, onConfirm, onCancel }) {
  useEffect(() => {
    // Capture phase + stopPropagation: Esc closes only this box, not the dialog underneath it.
    const onKey = (e) => {
      if (e.key === "Escape") { e.stopPropagation(); onCancel(); }
    };
    window.addEventListener("keydown", onKey, true);
    return () => window.removeEventListener("keydown", onKey, true);
  }, [onCancel]);

  return (
    <div className="modal-backdrop confirm-backdrop" onClick={busy ? undefined : onCancel}>
      <div className="modal confirm-modal" role="alertdialog" aria-modal="true"
        aria-labelledby="confirm-title" onClick={(e) => e.stopPropagation()}>
        <h2 id="confirm-title">{title}</h2>
        <div className="confirm-body">{children}</div>
        <div className="btn-row">
          <button type="button" className={danger ? "button danger solid" : "button primary"} disabled={busy} onClick={onConfirm} autoFocus>
            {busy ? "Please wait…" : confirmLabel}
          </button>
          <button type="button" className="button secondary" disabled={busy} onClick={onCancel}>Cancel</button>
        </div>
      </div>
    </div>
  );
}

const TAB_SUBTITLES = {
  citizen: {
    "Overview": "Your applications and IDs at a glance.",
    "My Digital ID": "Show this ID when you buy something. Keep it private.",
    "My Discounts": "Every discount a shop has recorded on your IDs.",
  },
  lgu: {
    "Overview": "What needs your attention today.",
    "Applications": "Review and decide on registrations from your area.",
  },
  establishment: {
    "Overview": "Today's discounts and your tax-relief total.",
    "Verify ID": "Check a customer's ID, then record the discount.",
    "Discounts": "Everything your shop has recorded.",
    "Tax Claims": "Claim back the discounts you have given.",
  },
  government: {
    "Overview": "Nationwide totals. No personal details.",
    "Registry": "Every registration and its status (view only).",
    "Tax Claims": "Review the claims shops have filed.",
    "Access Requests": "Decide who may use the LGU and shop dashboards.",
    "Ledger": "Proof that approved IDs have not been changed.",
  },
};

function getTabsForRole(role) {
  if (role === "citizen") return ["Overview", "My Digital ID", "My Discounts"];
  if (role === "lgu") return ["Overview", "Applications"];
  if (role === "establishment") return ["Overview", "Verify ID", "Discounts", "Tax Claims"];
  return ["Overview", "Registry", "Access Requests", "Tax Claims", "Ledger"];
}

function getTabIcon(tab, index) {
  if (index === 0) return <Home size={17} />;
  if (tab.includes("ID") || tab.includes("Verify")) return <QrCode size={17} />;
  if (tab.includes("Application")) return <ClipboardList size={17} />;
  if (tab === "Ledger") return <ShieldCheck size={17} />;
  if (tab === "Access Requests") return <Users size={17} />;
  return <WalletCards size={17} />;
}

function Dashboard({ role, setPage, logout, notice, setNotice }) {
  const [tab, setTab] = useState("Overview");
  const [menuOpen, setMenuOpen] = useState(false); // phone burger menu
  const [askLogout, setAskLogout] = useState(false);

  const selected = roles.find((r) => r.id === role) || roles[0];
  const tabs = getTabsForRole(role);

  // Who is logged in (name shown in the sidebar and top bar)
  const [account, setAccount] = useState(null);
  useEffect(() => {
    api("/me").then(setAccount).catch(() => {});
  }, []);
  const displayName = account?.fullName ?? "…";

  function selectTab(name) {
    setTab(name);
    setMenuOpen(false);
    window.scrollTo(0, 0);
  }

  return (
    <main className="dashboard-layout">
      {/* Sidebar */}
      <aside className={menuOpen ? "sidebar menu-open" : "sidebar"}>
        <div className="sidebar-head">
          <div className="sidebar-brand">
            <span className="brand-mark logo-text">CC</span>
            <b>CivicCareID</b>
          </div>
          <button
            className="dash-toggle"
            onClick={() => setMenuOpen(!menuOpen)}
            aria-label="Toggle menu"
            aria-expanded={menuOpen}
          >
            <span className="dash-toggle-label">{tab}</span>
            {menuOpen ? <X /> : <Menu />}
          </button>
        </div>

        <div className="sidebar-menu">
        <div className="sidebar-label">WORKSPACE</div>
        {tabs.map((t, i) => (
          <button
            key={t}
            className={tab === t ? "side-link active" : "side-link"}
            onClick={() => selectTab(t)}
          >
            {getTabIcon(t, i)} {t}
          </button>
        ))}

        <div className="sidebar-bottom">
          <div className="profile-mini">
            <span>{displayName.charAt(0)}</span>
            <div>
              <b>{displayName}</b>
              <small>{selected.label}</small>
            </div>
          </div>
          <button className="side-link" onClick={() => setAskLogout(true)}>
            <LogIn size={17} /> Log out
          </button>
        </div>
        </div>
      </aside>

      {askLogout && (
        <ConfirmDialog
          title="Log out?"
          confirmLabel="Log out"
          onConfirm={logout}
          onCancel={() => setAskLogout(false)}
        >
          <p>You will need to log in again to see your dashboard.</p>
        </ConfirmDialog>
      )}

      {/* Main content */}
      <section className="dashboard-main">
        <div className="dash-top">
          <div>
            <span className="eyebrow">CIVICCAREID PH / WORKSPACE</span>
            <h1>{tab}</h1>
            <p className="muted">
              {TAB_SUBTITLES[role]?.[tab] ?? "Welcome back."}
            </p>
          </div>
          <div className="dash-user">
            <span className="avatar-small">{displayName.charAt(0)}</span>
            <div>
              <b>{displayName}</b>
              <small>{selected.label}</small>
            </div>
            <ChevronDown size={16} />
          </div>
        </div>

        {notice && (
          <div className="demo-banner">
            <span>
              <BadgeCheck size={17} /> {notice}
            </span>
            <button onClick={() => setNotice("")}>×</button>
          </div>
        )}

        {role === "citizen" && (
          <CitizenContent tab={tab} setTab={selectTab} setPage={setPage} account={account} />
        )}
        {role === "lgu" && <LguContent tab={tab} setTab={selectTab} />}
        {role === "establishment" && <EstablishmentContent tab={tab} setTab={selectTab} />}
        {role === "government" && <GovernmentContent tab={tab} setTab={selectTab} />}
      </section>
    </main>
  );
}

function Metric({ label, value, note, icon: Icon }) {
  return (
    <div className="metric-card">
      <div className="metric-top">
        <span>{label}</span>
        <Icon size={19} />
      </div>
      <strong>{value}</strong>
      <small>{note}</small>
    </div>
  );
}

/* ==========================================================================
   Dashboard content: Citizen (Senior Citizen and/or PWD, real data)
   ========================================================================== */

const TYPE_LABEL = { SC: "Senior Citizen", PWD: "PWD" };

const STATUS_INFO = {
  SUBMITTED: { label: "Pending review", tone: "pending" },
  APPROVED: { label: "Approved", tone: "" },
  AMENDED: { label: "Approved (amended)", tone: "" },
  REJECTED: { label: "Not approved", tone: "rejected" },
  REVOKED: { label: "Revoked", tone: "rejected" },
  EXPIRED: { label: "Expired", tone: "rejected" },
};

function formatDate(value) {
  if (!value) return "";
  return new Date(value).toLocaleDateString("en-PH", {
    year: "numeric", month: "long", day: "numeric",
  });
}

function classificationLabel(value) {
  return CLASSIFICATIONS.find(([v]) => v === value)?.[1] ?? value;
}

function StatusPill({ status }) {
  const info = STATUS_INFO[status] ?? { label: status, tone: "pending" };
  return (
    <span className={`status-pill ${info.tone}`.trim()}>
      <CheckCircle2 size={15} /> {info.label}
    </span>
  );
}

/* The ID's QR code, for the establishment to scan. The code is signed by the server, names only the card,
   and works until the card's own expiry date; a revoked ID stops working at once because every scan is
   checked against the registry. */
function IdQrPanel({ token, registration: r, onRetry }) {
  if (!token) {
    return (
      <div className="id-qr-panel">
        <p className="muted">The QR code for this ID could not be loaded.</p>
        <button className="button secondary small" onClick={onRetry}>Try again</button>
      </div>
    );
  }
  return (
    <div className="id-qr-panel">
      <div className="id-qr" role="img" aria-label={`QR code of your ${TYPE_LABEL[r.recordType]} ID`}>
        <QRCodeSVG value={token} size={200} level="M" marginSize={2} />
      </div>
      <div>
        <b>Show this QR code at the counter</b>
        <p className="muted">
          The establishment scans it to check your ID. They only see that it is valid, its type
          {r.recordType === "SC" ? ", that you are 60 or older" : ""} and its expiry date, never your name,
          address{r.recordType === "PWD" ? " or disability" : ""}. The discount is then recorded on your ID
          automatically and appears under My Discounts.
        </p>
        <p className="muted">
          This code works until {formatDate(r.idCard.validUntil)}, the same as your card.
        </p>
      </div>
    </div>
  );
}

function CitizenContent({ tab, setTab, setPage, account }) {
  const [items, setItems] = useState(null);
  const [qrCodes, setQrCodes] = useState({});
  const [error, setError] = useState("");

  function load() {
    setError("");
    // The QR code of each usable card comes from /me/id-cards, keyed by registration id
    Promise.all([api("/me/registrations"), api("/me/id-cards")])
      .then(([registrations, cards]) => {
        setItems(registrations);
        setQrCodes(Object.fromEntries(cards.map((c) => [c.registrationId, c.qrToken])));
      })
      .catch((err) => setError(err.message));
  }
  useEffect(load, []);

  if (tab === "My Discounts") return <CitizenDiscounts />;

  if (error) {
    return (
      <div className="content-card">
        <p className="form-error" role="alert">{error}</p>
        <button className="button secondary" onClick={load}>Try again</button>
      </div>
    );
  }
  if (items === null) {
    return <div className="content-card"><p className="muted">Loading your records…</p></div>;
  }

  const firstName = account?.fullName?.split(" ")[0] ?? "";
  const missingTypes = ["SC", "PWD"].filter(
    (t) => !items.some((r) => r.recordType === t && ["SUBMITTED", "APPROVED", "AMENDED"].includes(r.status))
  );

  if (items.length === 0) {
    return (
      <div className="content-card">
        <span className="eyebrow">GET STARTED</span>
        <h2>Hello{firstName ? `, ${firstName}` : ""}.</h2>
        <p className="muted">
          You have not applied for an ID yet. Apply for a Senior Citizen or PWD
          ID and your local office will review it.
        </p>
        <button className="button primary" onClick={() => setPage("register")}>
          Apply for an ID <ArrowRight size={17} />
        </button>
      </div>
    );
  }

  if (tab === "My Digital ID") {
    const cards = items.filter((r) => r.idCard && (r.status === "APPROVED" || r.status === "AMENDED"));
    if (cards.length === 0) {
      return (
        <div className="content-card">
          <span className="eyebrow">DIGITAL IDENTIFICATION</span>
          <h2>Your ID is not ready yet</h2>
          <p className="muted">
            Your digital ID appears here as soon as your application is approved.
            You can follow its progress on the Overview page.
          </p>
          <button className="button secondary" onClick={() => setTab("Overview")}>
            Go to overview
          </button>
        </div>
      );
    }
    return (
      <div className="id-stack">
        {cards.map((r) => (
          <div className="content-card id-preview" key={r.id}>
            <div>
              <span className="eyebrow">DIGITAL IDENTIFICATION</span>
              <h2>{TYPE_LABEL[r.recordType]} ID</h2>
              <p className="muted">
                Issued {formatDate(r.idCard.issuedAt)} · Valid until {formatDate(r.idCard.validUntil)}
              </p>
            </div>

            <div className="sample-id">
              <div className="id-card-top">
                <div className="mini-seal">{r.recordType}</div>
                <div>
                  <b>REPUBLIC OF THE PHILIPPINES</b>
                  <small>
                    {r.recordType === "SC"
                      ? "SENIOR CITIZEN IDENTIFICATION"
                      : "PERSON WITH DISABILITY IDENTIFICATION"}
                  </small>
                </div>
                <BadgeCheck size={22} />
              </div>

              <div className="sample-id-person">
                <div className="avatar-placeholder">
                  {r.recordType === "SC" ? <Users size={30} /> : <HeartHandshake size={30} />}
                </div>
                <div>
                  <small>NAME</small>
                  <b>{r.applicant.fullName}</b>
                  <small>{r.recordType} ID NUMBER</small>
                  <b>{r.idCard.cardNumber}</b>
                </div>
              </div>

              <div className="id-warning">
                PROTOTYPE · SYNTHETIC DATA · NOT VALID FOR IDENTIFICATION
              </div>
            </div>

            <IdQrPanel token={qrCodes[r.id]} registration={r} onRetry={load} />
          </div>
        ))}
      </div>
    );
  }

  const approved = items.filter((r) => r.status === "APPROVED" || r.status === "AMENDED").length;
  const pending = items.filter((r) => r.status === "SUBMITTED").length;

  return (
    <>
      <div className="metric-grid">
        <Metric label="Applications" value={items.length} note="Senior Citizen and PWD" icon={ClipboardList} />
        <Metric label="Approved IDs" value={approved} note="Ready to use" icon={BadgeCheck} />
        <Metric label="Waiting for review" value={pending} note="With your local office" icon={FileCheck2} />
      </div>

      <div className="content-card">
        <span className="eyebrow">YOUR APPLICATIONS</span>
        <h2>Hello{firstName ? `, ${firstName}` : ""}.</h2>

        {items.map((r) => (
          <div className="registration-card" key={r.id}>
            <div className="status-row">
              <b>{TYPE_LABEL[r.recordType]} ID</b>
              <StatusPill status={r.status} />
            </div>

            <div className="oversight-row">
              <span>Submitted</span>
              <b>{formatDate(r.submittedAt)}</b>
            </div>
            <div className="oversight-row">
              <span>Local office</span>
              <b>{r.lguCode}</b>
            </div>
            {r.recordType === "PWD" && r.disabilityClassification && (
              <div className="oversight-row">
                <span>Disability classification</span>
                <b>{classificationLabel(r.disabilityClassification)}</b>
              </div>
            )}
            {r.idCard && (
              <div className="oversight-row">
                <span>ID number</span>
                <b>{r.idCard.cardNumber}</b>
              </div>
            )}
            {r.ledgerStatus && (
              <div className="oversight-row">
                <span>Ledger record</span>
                <b>{LEDGER_STATUS[r.ledgerStatus]}</b>
              </div>
            )}
            {r.reason && (
              <div className="oversight-row">
                <span>Reason from your local office</span>
                <b>{r.reason}</b>
              </div>
            )}
            {r.status === "SUBMITTED" && (
              <p className="muted">
                Your application is waiting for review. This page updates when you refresh it.
              </p>
            )}
          </div>
        ))}

        <div className="btn-row">
          <button className="button secondary" onClick={load}>Refresh</button>
          {missingTypes.length > 0 && (
            <button className="button primary" onClick={() => setPage("register")}>
              Apply for {missingTypes.map((t) => TYPE_LABEL[t]).join(" or ")} ID <ArrowRight size={17} />
            </button>
          )}
        </div>
      </div>
    </>
  );
}


/* ==========================================================================
   Dashboard content: LGU / OSCA staff (real review queue)
   ========================================================================== */

const LGU_FILTERS = [
  ["SUBMITTED", "Pending"],
  ["APPROVED", "Approved"],
  ["REJECTED", "Not approved"],
  ["REVOKED", "Revoked"],
  ["EXPIRED", "Expired"],
  ["ALL", "All"],
];

function ageFrom(dateString) {
  const born = new Date(dateString);
  const now = new Date();
  let age = now.getFullYear() - born.getFullYear();
  const monthDiff = now.getMonth() - born.getMonth();
  if (monthDiff < 0 || (monthDiff === 0 && now.getDate() < born.getDate())) age -= 1;
  return age;
}

function LguContent({ tab, setTab }) {
  const [counts, setCounts] = useState(null);
  const [refreshKey, setRefreshKey] = useState(0);

  useEffect(() => {
    Promise.all(
      ["SUBMITTED", "APPROVED", "REJECTED", "REVOKED"].map((status) =>
        api(`/registrations?status=${status}&size=1`).then((r) => r.totalElements)
      )
    )
      .then(([pending, approved, rejected, revoked]) =>
        setCounts({ pending, approved, notApproved: rejected + revoked })
      )
      .catch(() => setCounts(null));
  }, [refreshKey]);

  const show = (n) => (counts ? n : "…");
  const changed = () => setRefreshKey((k) => k + 1);

  return (
    <>
      <div className="metric-grid">
        <Metric label="Pending applications" value={show(counts?.pending)} note="Waiting for review" icon={ClipboardList} />
        <Metric label="Approved IDs" value={show(counts?.approved)} note="Currently valid" icon={CheckCircle2} />
        <Metric label="Not approved" value={show(counts?.notApproved)} note="Rejected or revoked" icon={ShieldCheck} />
      </div>

      {tab === "Applications" ? (
        <ApplicationsPanel refreshKey={refreshKey} onChanged={changed} />
      ) : (
        <ApplicationsPanel
          compact
          refreshKey={refreshKey}
          onChanged={changed}
          onSeeAll={() => setTab("Applications")}
        />
      )}
    </>
  );
}

function ApplicationsPanel({ compact = false, readOnly = false, refreshKey, onChanged, onSeeAll }) {
  const [filter, setFilter] = useState(readOnly ? "APPROVED" : "SUBMITTED");
  const [page, setPage] = useState(0);
  const [data, setData] = useState(null);
  const [error, setError] = useState("");
  const [openId, setOpenId] = useState(null);
  const [flash, setFlash] = useState("");
  const size = compact ? 5 : 10;

  function load() {
    setError("");
    const params = new URLSearchParams({ page, size });
    if (filter !== "ALL") params.set("status", filter);
    // Pending: oldest first (fair queue). Everything else: newest first.
    params.set("sort", filter === "SUBMITTED" ? "submittedAt,asc" : "submittedAt,desc");
    api(`/registrations?${params}`)
      .then(setData)
      .catch((err) => setError(err.message));
  }
  useEffect(load, [filter, page, refreshKey]);

  function pickFilter(value) {
    setFilter(value);
    setPage(0);
    setFlash("");
  }

  return (
    <div className="content-card">
      <div className="card-heading">
        <div>
          <span className="eyebrow">{readOnly ? "NATIONAL REGISTRY" : "REGISTRATION QUEUE"}</span>
          <h2>{readOnly ? "Registered IDs" : compact ? "Waiting for your review" : "Applications"}</h2>
        </div>
        {compact && (
          <button className="button secondary small" onClick={onSeeAll}>
            All applications
          </button>
        )}
      </div>

      {!compact && (
        <div className="filter-chips" role="group" aria-label="Filter by status">
          {LGU_FILTERS.map(([value, label]) => (
            <button
              key={value}
              className={filter === value ? "chip active" : "chip"}
              onClick={() => pickFilter(value)}
            >
              {label}
            </button>
          ))}
        </div>
      )}

      {flash && (
        <div className="demo-banner">
          <span><BadgeCheck size={17} /> {flash}</span>
          <button onClick={() => setFlash("")} aria-label="Dismiss">×</button>
        </div>
      )}

      {error && <p className="form-error" role="alert">{error}</p>}
      {!data && !error && <p className="muted">Loading applications…</p>}

      {data && data.content.length === 0 && (
        <p className="muted">
          {filter === "SUBMITTED"
            ? (readOnly ? "Nothing is waiting for review right now." : "All caught up. No applications are waiting for review.")
            : "No applications match this filter."}
        </p>
      )}

      {data && data.content.length > 0 && (
        <div className="table-wrap">
          <table>
            <thead>
              <tr>
                <th>Applicant</th>
                <th>ID type</th>
                <th>Submitted</th>
                <th>Status</th>
                <th>Action</th>
              </tr>
            </thead>
            <tbody>
              {data.content.map((r) => (
                <tr key={r.id}>
                  <td data-label="Applicant"><b>{r.fullName}</b></td>
                  <td data-label="ID type">{TYPE_LABEL[r.recordType]}</td>
                  <td data-label="Submitted">{formatDate(r.submittedAt)}</td>
                  <td data-label="Status"><StatusPill status={r.status} /></td>
                  <td>
                    <button className="table-action" onClick={() => setOpenId(r.id)}>
                      {r.status === "SUBMITTED" && !readOnly ? "Review" : "View"}
                    </button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}

      {!compact && data && data.totalPages > 1 && (
        <div className="pager">
          <button className="button secondary small" disabled={page === 0} onClick={() => setPage(page - 1)}>
            Previous
          </button>
          <span className="muted">Page {page + 1} of {data.totalPages}</span>
          <button
            className="button secondary small"
            disabled={page + 1 >= data.totalPages}
            onClick={() => setPage(page + 1)}
          >
            Next
          </button>
        </div>
      )}

      {openId && (
        <ReviewDialog
          id={openId}
          readOnly={readOnly}
          onClose={() => setOpenId(null)}
          onDone={(message) => {
            setOpenId(null);
            setFlash(message);
            load();
            onChanged();
          }}
        />
      )}
    </div>
  );
}

function ReviewDialog({ id, readOnly = false, onClose, onDone }) {
  const [detail, setDetail] = useState(null);
  const [error, setError] = useState("");
  const [mode, setMode] = useState(null); // "reject" | "revoke" | null
  const [reason, setReason] = useState("");
  const [busy, setBusy] = useState(false);
  const [confirmApprove, setConfirmApprove] = useState(false);

  useEffect(() => {
    api(`/registrations/${id}`).then(setDetail).catch((err) => setError(err.message));
  }, [id]);

  useEffect(() => {
    const onKey = (e) => e.key === "Escape" && onClose();
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [onClose]);

  async function act(kind) {
    setBusy(true);
    setError("");
    try {
      await api(`/registrations/${id}/${kind}`, {
        method: "POST",
        body: kind === "approve" ? undefined : { reason: reason.trim() },
      });
      const verb = { approve: "Approved", reject: "Rejected", revoke: "Revoked" }[kind];
      onDone(`${verb} ${detail.applicant.fullName}'s ${TYPE_LABEL[detail.recordType]} application.`);
    } catch (err) {
      setError(err.message);
      setConfirmApprove(false);
      setBusy(false);
    }
  }

  const canDecide = !readOnly && detail?.status === "SUBMITTED";
  const canRevoke = detail && (detail.status === "APPROVED" || detail.status === "AMENDED");

  return (
    <div className="modal-backdrop" onClick={onClose}>
      <div
        className="modal"
        role="dialog"
        aria-modal="true"
        aria-labelledby="review-title"
        onClick={(e) => e.stopPropagation()}
      >
        <div className="card-heading">
          <div>
            <span className="eyebrow">APPLICATION DETAILS</span>
            <h2 id="review-title">
              {detail ? `${TYPE_LABEL[detail.recordType]} ID` : "Loading…"}
            </h2>
          </div>
          <button className="icon-button" onClick={onClose} aria-label="Close">
            <X size={18} />
          </button>
        </div>

        {detail && (
          <div className="detail-list">
            <div className="oversight-row">
              <span>Status</span>
              <StatusPill status={detail.status} />
            </div>
            <div className="oversight-row">
              <span>Applicant</span>
              <b>{detail.applicant.fullName}</b>
            </div>
            <div className="oversight-row">
              <span>Date of birth</span>
              <b>{formatDate(detail.applicant.birthDate)} (age {ageFrom(detail.applicant.birthDate)})</b>
            </div>
            <div className="oversight-row">
              <span>Address</span>
              <b>{detail.applicant.address}</b>
            </div>
            {detail.applicant.contactNumber && (
              <div className="oversight-row">
                <span>Contact number</span>
                <b>{detail.applicant.contactNumber}</b>
              </div>
            )}
            {detail.recordType === "PWD" && detail.disabilityClassification && (
              <div className="oversight-row">
                <span>Disability classification</span>
                <b>{classificationLabel(detail.disabilityClassification)}</b>
              </div>
            )}
            <div className="oversight-row">
              <span>Local office</span>
              <b>{detail.lguCode}</b>
            </div>
            <div className="oversight-row">
              <span>Submitted</span>
              <b>{formatDate(detail.submittedAt)}</b>
            </div>
            {detail.reviewedAt && (
              <div className="oversight-row">
                <span>Reviewed</span>
                <b>{formatDate(detail.reviewedAt)}</b>
              </div>
            )}
            {detail.idCard && (
              <div className="oversight-row">
                <span>ID number</span>
                <b>{detail.idCard.cardNumber}</b>
              </div>
            )}
            {detail.ledgerStatus && (
              <div className="oversight-row">
                <span>Ledger record</span>
                <b>{LEDGER_STATUS[detail.ledgerStatus]}</b>
              </div>
            )}
            {detail.reason && (
              <div className="oversight-row">
                <span>Reason</span>
                <b>{detail.reason}</b>
              </div>
            )}
          </div>
        )}

        {readOnly && detail?.status === "SUBMITTED" && (
          <p className="muted">This view is read-only. Decisions on pending applications are made by LGU staff.</p>
        )}

        {confirmApprove && detail && (
          <ConfirmDialog
            title={`Approve ${detail.applicant.fullName}?`}
            confirmLabel="Yes, approve"
            busy={busy}
            onConfirm={() => act("approve")}
            onCancel={() => setConfirmApprove(false)}
          >
            <p>
              This issues a {TYPE_LABEL[detail.recordType]} ID number right away and the applicant
              will see it on their dashboard. Check the details first.
            </p>
          </ConfirmDialog>
        )}

        {mode && (
          <div>
            <label className="field-label" htmlFor="reason">
              {mode === "reject" ? "Reason for rejecting" : "Reason for revoking"} (the applicant will see this)
            </label>
            <textarea
              id="reason"
              rows={3}
              maxLength={500}
              value={reason}
              onChange={(e) => setReason(e.target.value)}
              autoFocus
            />
          </div>
        )}

        {error && <p className="form-error" role="alert">{error}</p>}

        {detail && (canDecide || canRevoke) && (
          <div className="btn-row">
            {!mode && canDecide && (
              <>
                <button className="button primary" disabled={busy} onClick={() => setConfirmApprove(true)}>
                  {busy ? "Approving..." : "Approve"}
                </button>
                <button className="button danger" disabled={busy} onClick={() => setMode("reject")}>
                  Reject…
                </button>
              </>
            )}
            {!mode && canRevoke && (
              <button className="button danger" onClick={() => setMode("revoke")}>
                Revoke ID…
              </button>
            )}
            {mode && (
              <>
                <button
                  className="button danger solid"
                  disabled={busy || reason.trim() === ""}
                  onClick={() => act(mode)}
                >
                  {busy ? "Saving..." : mode === "reject" ? "Confirm rejection" : "Confirm revoke"}
                </button>
                <button
                  className="button secondary"
                  disabled={busy}
                  onClick={() => { setMode(null); setReason(""); setError(""); }}
                >
                  Cancel
                </button>
              </>
            )}
          </div>
        )}
      </div>
    </div>
  );
}

/* ==========================================================================
   Dashboard content: Establishment (real ID checks and discount log)
   ========================================================================== */

const DISCOUNT_CATEGORIES = [
  ["MEDICINE", "Medicine"],
  ["FOOD_AND_DINING", "Food and dining"],
  ["GROCERIES", "Groceries"],
  ["TRANSPORT", "Transport"],
  ["HEALTH_SERVICES", "Health services"],
  ["OTHER", "Other"],
];
const CATEGORY_LABEL = Object.fromEntries(DISCOUNT_CATEGORIES);
const DISCOUNT_RATE = 0.2; // preview only; the server calculates the real amount

function peso(value) {
  return "₱" + Number(value).toLocaleString("en-PH", {
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  });
}

function formatDateTime(value) {
  return new Date(value).toLocaleString("en-PH", { dateStyle: "medium", timeStyle: "short" });
}

function EstablishmentContent({ tab, setTab }) {
  const [refreshKey, setRefreshKey] = useState(0);

  if (tab === "Verify ID") {
    return <VerifyPanel onLogged={() => setRefreshKey((k) => k + 1)} />;
  }
  if (tab === "Discounts") {
    return <DiscountHistory refreshKey={refreshKey} />;
  }
  if (tab === "Tax Claims") {
    return <ShopTaxClaims />;
  }
  return <EstablishmentOverview refreshKey={refreshKey} setTab={setTab} />;
}

function EstablishmentOverview({ refreshKey, setTab }) {
  const [summary, setSummary] = useState(null);
  const [recent, setRecent] = useState(null);
  const [error, setError] = useState("");

  useEffect(() => {
    setError("");
    Promise.all([api("/discounts/summary"), api("/discounts?page=0&size=5")])
      .then(([s, r]) => {
        setSummary(s);
        setRecent(r.content);
      })
      .catch((err) => setError(err.message));
  }, [refreshKey]);

  const show = (v) => (summary ? v : "…");

  return (
    <>
      <div className="metric-grid">
        <Metric label="Discounts today" value={show(summary?.transactionsToday)} note="Recorded since midnight" icon={WalletCards} />
        <Metric label="Total discounts logged" value={show(summary?.totalTransactions)} note="All time" icon={FileCheck2} />
        <Metric
          label="Total discount given"
          value={show(summary && peso(summary.totalDiscountGiven))}
          note="Basis for tax-relief claims"
          icon={QrCode}
        />
      </div>

      <div className="content-card">
        <div className="card-heading">
          <div>
            <span className="eyebrow">RECENT DISCOUNTS</span>
            <h2>Latest activity</h2>
          </div>
          <button className="button primary small" onClick={() => setTab("Verify ID")}>
            <QrCode size={17} /> Verify an ID
          </button>
        </div>
        {error && <p className="form-error" role="alert">{error}</p>}
        {!recent && !error && <p className="muted">Loading…</p>}
        {recent && recent.length === 0 && (
          <p className="muted">
            No discounts recorded yet. Check a customer's ID, then record the discount you gave.
          </p>
        )}
        {recent && recent.length > 0 && <DiscountTable rows={recent} />}
        {recent && recent.length > 0 && (
          <div className="action-row">
            <button className="button secondary small" onClick={() => setTab("Discounts")}>
              See all discounts
            </button>
          </div>
        )}
      </div>
    </>
  );
}

function DiscountTable({ rows, showShop = false }) {
  const [selected, setSelected] = useState(null);
  return (
    <>
      <div className="table-wrap">
        <table>
          <thead>
            <tr>
              <th>Date</th>
              {showShop && <th>Establishment</th>}
              <th>ID type</th>
              <th>Category</th>
              <th>Purchase</th>
              <th>Discount</th>
              <th>Details</th>
            </tr>
          </thead>
          <tbody>
            {rows.map((r) => (
              <tr key={r.id}>
                <td data-label="Date">{formatDateTime(r.createdAt)}</td>
                {showShop && <td data-label="Establishment">{r.establishmentName}</td>}
                <td data-label="ID type">{TYPE_LABEL[r.recordType]}</td>
                <td data-label="Category">{CATEGORY_LABEL[r.category] ?? r.category}</td>
                <td data-label="Purchase">{peso(r.purchaseAmount)}</td>
                <td data-label="Discount"><b>{peso(r.discountAmount)}</b></td>
                <td>
                  <button className="table-action" onClick={() => setSelected(r)}>View</button>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      {selected && <DiscountDetailsDialog row={selected} onClose={() => setSelected(null)} />}
    </>
  );
}

function DiscountDetailsDialog({ row, onClose }) {
  useEffect(() => {
    const onKey = (e) => e.key === "Escape" && onClose();
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [onClose]);

  const customerPays = Number(row.purchaseAmount) - Number(row.discountAmount);
  const when = new Date(row.createdAt).toLocaleString("en-PH", { dateStyle: "long", timeStyle: "medium" });

  return (
    <div className="modal-backdrop" onClick={onClose}>
      <div
        className="modal"
        role="dialog"
        aria-modal="true"
        aria-labelledby="discount-title"
        onClick={(e) => e.stopPropagation()}
      >
        <div className="card-heading">
          <div>
            <span className="eyebrow">DISCOUNT DETAILS</span>
            <h2 id="discount-title">{CATEGORY_LABEL[row.category] ?? row.category}</h2>
          </div>
          <button className="icon-button" onClick={onClose} aria-label="Close">
            <X size={18} />
          </button>
        </div>
        <div className="detail-list">
          <div className="oversight-row"><span>Date and time</span><b>{when}</b></div>
          {row.establishmentName && (
            <div className="oversight-row"><span>Establishment</span><b>{row.establishmentName}</b></div>
          )}
          <div className="oversight-row"><span>ID type</span><b>{TYPE_LABEL[row.recordType]}</b></div>
          <div className="oversight-row"><span>Purchase amount</span><b>{peso(row.purchaseAmount)}</b></div>
          <div className="oversight-row"><span>Discount rate</span><b>20%</b></div>
          <div className="oversight-row"><span>Discount given</span><b>{peso(row.discountAmount)}</b></div>
          <div className="oversight-row"><span>Amount paid</span><b>{peso(customerPays)}</b></div>
          <div className="oversight-row"><span>Reference number</span><b className="ref-number">{row.id}</b></div>
        </div>
        <div className="btn-row">
          <button className="button secondary" onClick={onClose}>Close</button>
        </div>
      </div>
    </div>
  );
}

function CitizenDiscounts() {
  const [page, setPage] = useState(0);
  const [data, setData] = useState(null);
  const [saved, setSaved] = useState(null);
  const [error, setError] = useState("");

  useEffect(() => {
    setError("");
    Promise.all([api(`/me/discounts?page=${page}&size=10`), api("/me/discounts/summary")])
      .then(([list, summary]) => {
        setData(list);
        setSaved(summary.totalSaved);
      })
      .catch((err) => setError(err.message));
  }, [page]);

  return (
    <>
      <div className="metric-grid">
        <Metric
          label="Total savings"
          value={saved === null ? "…" : peso(saved)}
          note="From discounts on your IDs"
          icon={WalletCards}
        />
        <Metric
          label="Discounts used"
          value={data ? data.totalElements : "…"}
          note="Recorded by establishments"
          icon={FileCheck2}
        />
      </div>

      <div className="content-card">
        <span className="eyebrow">DISCOUNT HISTORY</span>
        <h2>Discounts on your IDs</h2>
        <p className="muted">
          Every time a shop records a discount on your Senior Citizen or PWD ID, it appears here.
          If you see one you do not recognise, tell your local office.
        </p>
        {error && <p className="form-error" role="alert">{error}</p>}
        {!data && !error && <p className="muted">Loading…</p>}
        {data && data.content.length === 0 && (
          <p className="muted">No discounts recorded yet. Show your ID at a participating establishment.</p>
        )}
        {data && data.content.length > 0 && <DiscountTable rows={data.content} showShop />}
        {data && data.totalPages > 1 && (
          <div className="pager">
            <button className="button secondary small" disabled={page === 0} onClick={() => setPage(page - 1)}>
              Previous
            </button>
            <span className="muted">Page {page + 1} of {data.totalPages}</span>
            <button
              className="button secondary small"
              disabled={page + 1 >= data.totalPages}
              onClick={() => setPage(page + 1)}
            >
              Next
            </button>
          </div>
        )}
      </div>
    </>
  );
}

function DiscountHistory({ refreshKey }) {
  const [page, setPage] = useState(0);
  const [data, setData] = useState(null);
  const [error, setError] = useState("");

  useEffect(() => {
    setError("");
    api(`/discounts?page=${page}&size=10`).then(setData).catch((err) => setError(err.message));
  }, [page, refreshKey]);

  return (
    <div className="content-card">
      <span className="eyebrow">DISCOUNT LOG</span>
      <h2>Your recorded discounts</h2>
      <p className="muted">Newest first. Only discounts recorded by your establishment appear here.</p>
      {error && <p className="form-error" role="alert">{error}</p>}
      {!data && !error && <p className="muted">Loading…</p>}
      {data && data.content.length === 0 && <p className="muted">No discounts recorded yet.</p>}
      {data && data.content.length > 0 && <DiscountTable rows={data.content} />}
      {data && data.totalPages > 1 && (
        <div className="pager">
          <button className="button secondary small" disabled={page === 0} onClick={() => setPage(page - 1)}>
            Previous
          </button>
          <span className="muted">Page {page + 1} of {data.totalPages}</span>
          <button
            className="button secondary small"
            disabled={page + 1 >= data.totalPages}
            onClick={() => setPage(page + 1)}
          >
            Next
          </button>
        </div>
      )}
    </div>
  );
}

const VERIFY_MESSAGES = {
  EXPIRED: ["warn", "This ID has expired.", "Do not apply a discount. The customer can renew it with their local office."],
  NOT_ACTIVE: ["bad", "This ID is no longer active.", "It may have been revoked. Do not apply a discount."],
  NOT_FOUND: ["bad", "No ID with this number was found.", "Check the number for typing mistakes. If it is correct, the ID may be fake. Do not apply a discount."],
  NOT_GENUINE: ["bad", "This QR code is not genuine.", "It was not issued by CivicCareID or it was changed. The ID may be fake. Do not apply a discount."],
};

/* Camera scanner for ID QR codes. The scanning library is loaded only when it is first needed, so the
   rest of the site stays small. A photo of the QR can be uploaded instead (e.g. a laptop without a camera). */
async function loadQrScanner() {
  return (await import("qr-scanner")).default;
}

function QrScannerBox({ onCode, disabled }) {
  const videoRef = useRef(null);
  const onCodeRef = useRef(onCode);
  const [active, setActive] = useState(false);
  const [problem, setProblem] = useState("");

  useEffect(() => {
    onCodeRef.current = onCode;
  });

  useEffect(() => {
    if (!active) return undefined;
    let scanner = null;
    let cancelled = false;
    loadQrScanner()
      .then((QrScanner) => {
        if (cancelled) return;
        scanner = new QrScanner(
          videoRef.current,
          (result) => {
            setActive(false);
            onCodeRef.current(result.data);
          },
          { preferredCamera: "environment", highlightScanRegion: true, highlightCodeOutline: true,
            returnDetailedScanResult: true, maxScansPerSecond: 10 }
        );
        return scanner.start();
      })
      .catch(() => {
        if (cancelled) return;
        setProblem("The camera could not be opened. Allow camera access in your browser, upload a photo of the QR code, or type the card number.");
        setActive(false);
      });
    return () => {
      cancelled = true;
      if (scanner) {
        scanner.stop();
        scanner.destroy();
      }
    };
  }, [active]);

  async function start() {
    setProblem("");
    if (!window.isSecureContext) {
      setProblem("The camera only works on a secure (https) connection. Upload a photo of the QR code or type the card number.");
      return;
    }
    try {
      const QrScanner = await loadQrScanner();
      if (!(await QrScanner.hasCamera())) {
        setProblem("No camera was found on this device. Upload a photo of the QR code or type the card number.");
        return;
      }
      setActive(true);
    } catch {
      setProblem("The scanner could not start. Upload a photo of the QR code or type the card number.");
    }
  }

  async function scanPhoto(e) {
    const file = e.target.files?.[0];
    e.target.value = "";
    if (!file) return;
    setProblem("");
    try {
      const QrScanner = await loadQrScanner();
      const result = await QrScanner.scanImage(file, { returnDetailedScanResult: true });
      onCodeRef.current(result.data);
    } catch {
      setProblem("No QR code was found in that photo. Try a sharper, closer photo, or type the card number.");
    }
  }

  return (
    <div className="scan-box">
      {active ? (
        <>
          <div className="qr-video-wrap">
            <video ref={videoRef} muted playsInline aria-label="Camera view: point it at the QR code on the ID" />
          </div>
          <p className="muted">Point the camera at the QR code on the customer's ID.</p>
          <button className="button secondary" onClick={() => setActive(false)}>Stop camera</button>
        </>
      ) : (
        <div className="btn-row">
          <button className="button primary" onClick={start} disabled={disabled}>
            <Camera size={17} /> Scan QR code
          </button>
          <label className={`button secondary${disabled ? " disabled" : ""}`}>
            <Upload size={17} /> Upload a photo
            <input type="file" accept="image/*" hidden disabled={disabled} onChange={scanPhoto} />
          </label>
        </div>
      )}
      {problem && <p className="form-error" role="alert">{problem}</p>}
    </div>
  );
}

function VerifyPanel({ onLogged }) {
  const [mode, setMode] = useState("scan");
  const [cardNumber, setCardNumber] = useState("");
  // What the current result refers to: { qrToken } after a scan, { cardNumber } when typed
  const [idRef, setIdRef] = useState(null);
  const [result, setResult] = useState(null);
  const [checking, setChecking] = useState(false);
  const [error, setError] = useState("");
  const [category, setCategory] = useState("MEDICINE");
  const [amount, setAmount] = useState("");
  const [logging, setLogging] = useState(false);
  const [flash, setFlash] = useState("");
  const [confirmLog, setConfirmLog] = useState(false);
  // One Idempotency-Key per discount: a retry of the same discount reuses it, so it is never logged twice
  const pendingDiscount = useRef(null);

  function clearResult() {
    setResult(null);
    setIdRef(null);
  }

  async function check(ref) {
    setChecking(true);
    setError("");
    setFlash("");
    clearResult();
    try {
      setResult(await api("/id-verifications", { method: "POST", body: ref }));
      setIdRef(ref);
    } catch (err) {
      setError(err.message);
    } finally {
      setChecking(false);
    }
  }

  function checkTyped(e) {
    e.preventDefault();
    check({ cardNumber: cardNumber.trim() });
  }

  function switchMode(next) {
    setMode(next);
    setError("");
    clearResult();
  }

  const amountOk = /^\d{1,9}(\.\d{1,2})?$/.test(amount) && Number(amount) > 0;

  function askRecord(e) {
    e.preventDefault();
    if (amountOk) setConfirmLog(true);
  }

  async function record() {
    setLogging(true);
    setError("");
    // The server checks the same ID again (the scanned code or the typed number) and ties the discount to it
    const body = { ...idRef, category, purchaseAmount: Number(amount) };
    const signature = JSON.stringify(body);
    if (pendingDiscount.current?.signature !== signature) {
      pendingDiscount.current = { signature, key: crypto.randomUUID() };
    }
    try {
      const saved = await api("/discounts", {
        method: "POST",
        body,
        headers: { "Idempotency-Key": pendingDiscount.current.key },
      });
      pendingDiscount.current = null;
      setFlash(`Recorded a ${peso(saved.discountAmount)} discount on a ${peso(saved.purchaseAmount)} purchase.`);
      clearResult();
      setCardNumber("");
      setAmount("");
      onLogged();
    } catch (err) {
      setError(err.message);
    } finally {
      setLogging(false);
      setConfirmLog(false);
    }
  }

  const valid = result?.outcome === "VALID";
  const message = result && VERIFY_MESSAGES[result.outcome];

  return (
    <div className="content-card verify-card">
      <span className="eyebrow">ID VERIFICATION</span>
      <h2>Check an SC / PWD ID</h2>
      <p className="muted">
        Scan the QR code on the customer's ID. If you cannot scan it, type the ID number instead. You will only see
        whether the ID is valid, its type and, for Senior Citizen IDs, whether the age requirement is met.
      </p>

      {flash && (
        <div className="demo-banner">
          <span><BadgeCheck size={17} /> {flash}</span>
          <button onClick={() => setFlash("")} aria-label="Dismiss">×</button>
        </div>
      )}

      <div className="filter-chips" role="group" aria-label="How to check the ID">
        <button className={mode === "scan" ? "chip active" : "chip"} onClick={() => switchMode("scan")}>
          <QrCode size={15} /> Scan QR code
        </button>
        <button className={mode === "type" ? "chip active" : "chip"} onClick={() => switchMode("type")}>
          <Keyboard size={15} /> Type ID number
        </button>
      </div>

      {mode === "scan" ? (
        <>
          <QrScannerBox onCode={(qrToken) => check({ qrToken })} disabled={checking || logging} />
          {checking && <p className="muted" role="status">Checking the ID…</p>}
        </>
      ) : (
        <form className="verify-input" onSubmit={checkTyped}>
          <input
            value={cardNumber}
            onChange={(e) => { setCardNumber(e.target.value); clearResult(); }}
            placeholder="e.g. SC-2026-12345678"
            aria-label="ID number"
            autoComplete="off"
            maxLength={30}
            required
          />
          <button className="button primary" disabled={checking || cardNumber.trim() === ""}>
            <BadgeCheck size={17} /> {checking ? "Checking..." : "Verify ID"}
          </button>
        </form>
      )}

      {error && <p className="form-error" role="alert">{error}</p>}

      {valid && (
        <div className="verification-result" role="status">
          <CheckCircle2 size={26} />
          <div>
            <b>Valid {TYPE_LABEL[result.recordType]} ID</b>
            {result.recordType === "SC" && (
              <p>{result.seniorAgeConfirmed ? "Age requirement (60 or older) confirmed." : "Age requirement not met."}</p>
            )}
            {result.recordType === "PWD" && <p>Registered PWD ID in good standing.</p>}
            <p>Valid until {formatDate(result.validUntil)}.</p>
            <small>
              {idRef?.qrToken ? "Checked by QR code. " : ""}
              Names, birth dates, addresses and disability details are never shown to establishments.
            </small>
          </div>
        </div>
      )}

      {message && (
        <div className={`verification-result ${message[0]}`} role="alert">
          <X size={26} />
          <div>
            <b>{message[1]}</b>
            <p>{message[2]}</p>
          </div>
        </div>
      )}

      {valid && (
        <form className="discount-form" onSubmit={askRecord}>
          <h3>Record the discount</h3>
          <div className="form-grid">
            <div>
              <label className="field-label" htmlFor="category">What was sold</label>
              <select id="category" value={category} onChange={(e) => setCategory(e.target.value)}>
                {DISCOUNT_CATEGORIES.map(([value, label]) => (
                  <option key={value} value={value}>{label}</option>
                ))}
              </select>
            </div>
            <div>
              <label className="field-label" htmlFor="amount">Purchase amount (₱, before discount)</label>
              <input
                id="amount"
                inputMode="decimal"
                placeholder="0.00"
                value={amount}
                onChange={(e) => setAmount(e.target.value.trim())}
                autoComplete="off"
              />
            </div>
          </div>
          {amountOk && (
            <p className="discount-preview">
              Discount to give (20%): <b>{peso(Number(amount) * DISCOUNT_RATE)}</b>
              {" · "}Customer pays <b>{peso(Number(amount) * (1 - DISCOUNT_RATE))}</b>
            </p>
          )}
          {amount !== "" && !amountOk && (
            <p className="form-error">Enter an amount like 1250 or 1250.50 (up to 2 decimal places).</p>
          )}
          <div className="btn-row">
            <button className="button primary" disabled={!amountOk || logging}>
              <WalletCards size={17} /> {logging ? "Saving..." : "Record discount"}
            </button>
          </div>
        </form>
      )}

      {confirmLog && amountOk && (
        <ConfirmDialog
          title="Record this discount?"
          confirmLabel="Yes, record it"
          busy={logging}
          onConfirm={record}
          onCancel={() => setConfirmLog(false)}
        >
          <p>
            {CATEGORY_LABEL[category]} purchase of <b>{peso(Number(amount))}</b> on a {TYPE_LABEL[result?.recordType]} ID.
            Discount given: <b>{peso(Number(amount) * DISCOUNT_RATE)}</b>.
          </p>
          <p>It is added to your tax-claim list and the customer can see it on their own dashboard. It cannot be edited afterwards.</p>
        </ConfirmDialog>
      )}
    </div>
  );
}

/* ==========================================================================
   Dashboard content: Government agency
   ========================================================================== */

function GovernmentContent({ tab, setTab }) {
  if (tab === "Ledger") return <AdminLedger />;
  if (tab === "Access Requests") return <AdminAccess />;
  if (tab === "Registry") return <ApplicationsPanel readOnly refreshKey={0} onChanged={() => {}} />;
  if (tab === "Tax Claims") return <AdminClaims />;
  return <AdminOverview setTab={setTab} />;
}

const LEDGER_STATUS = {
  PENDING: "Being recorded…",
  CONFIRMED: "Recorded ✓",
  FAILED: "Recording failed (will be checked)",
};

const LEDGER_OPS = { REGISTER: "ID approved", REVOKE: "ID revoked", EXPIRE: "ID expired" };

function shortHash(hash) {
  return hash ? `${hash.slice(0, 10)}…${hash.slice(-6)}` : "—";
}

/* Re-checks the whole hash chain and shows the latest entries. Hashes only: no personal data. */
function AdminLedger() {
  const [report, setReport] = useState(null);
  const [entries, setEntries] = useState(null);
  const [error, setError] = useState("");
  const [checking, setChecking] = useState(false);

  async function load() {
    setChecking(true);
    setError("");
    try {
      const [r, e] = await Promise.all([api("/admin/ledger/consistency"), api("/admin/ledger/entries?size=10")]);
      setReport(r);
      setEntries(e);
    } catch (err) {
      setError(err.message);
    } finally {
      setChecking(false);
    }
  }
  useEffect(() => { load(); }, []);

  return (
    <>
      <div className="content-card">
        <div className="card-heading">
          <div>
            <span className="eyebrow">TAMPER-EVIDENT LEDGER</span>
            <h2>Ledger integrity</h2>
          </div>
          <button className="button secondary small" onClick={load} disabled={checking}>
            {checking ? "Checking…" : "Check again"}
          </button>
        </div>
        <p className="muted">
          Every approved or revoked ID is written to a ledger where each entry contains the fingerprint
          (hash) of the entry before it. Changing or deleting anything, even directly in the database,
          breaks the chain, and this check will say so. No names or personal details are stored in it.
        </p>
        {error && <p className="form-error" role="alert">{error}</p>}
        {!report && !error && <p className="muted">Checking the ledger…</p>}
        {report && (
          <div className={report.intact ? "verification-result" : "verification-result bad"} role="status">
            {report.intact ? <CheckCircle2 size={26} /> : <X size={26} />}
            <div>
              <b>{report.intact ? "Ledger intact" : "Problem found"}</b>
              <p>
                {report.intact
                  ? `All ${report.entries} entr${report.entries === 1 ? "y" : "ies"} checked. Nothing has been changed.`
                  : report.problem}
              </p>
              <small>Checked {formatDateTime(report.checkedAt)}{report.headHash ? ` · latest fingerprint ${shortHash(report.headHash)}` : ""}</small>
            </div>
          </div>
        )}
      </div>

      {report && (
        <div className="metric-grid">
          <Metric label="Ledger entries" value={report.entries} note="Written and chained" icon={ShieldCheck} />
          <Metric label="Waiting to be written" value={report.pendingWrites} note="Added within seconds" icon={ClipboardList} />
          <Metric label="Failed writes" value={report.failedWrites} note="Need attention if above 0" icon={X} />
        </div>
      )}

      <div className="content-card">
        <span className="eyebrow">LATEST ENTRIES</span>
        <h2>Recent ledger activity</h2>
        {entries && entries.length === 0 && <p className="muted">No entries yet. They appear after the first approval.</p>}
        {entries && entries.length > 0 && (
          <div className="table-wrap">
            <table>
              <thead>
                <tr><th>#</th><th>What happened</th><th>Fingerprint</th><th>Written</th></tr>
              </thead>
              <tbody>
                {entries.map((e) => (
                  <tr key={e.seq}>
                    <td data-label="Entry"><b>{e.seq}</b></td>
                    <td data-label="What happened">{LEDGER_OPS[e.operation] ?? e.operation}</td>
                    <td data-label="Fingerprint"><span className="ref-number">{shortHash(e.entryHash)}</span></td>
                    <td data-label="Written">{formatDateTime(e.createdAt)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </div>
    </>
  );
}

function AdminOverview({ setTab }) {
  const [stats, setStats] = useState(null);
  const [error, setError] = useState("");
  const [accessWaiting, setAccessWaiting] = useState(null);

  useEffect(() => {
    api("/admin/overview").then(setStats).catch((err) => setError(err.message));
    api("/admin/access-requests/pending-count").then((r) => setAccessWaiting(r.pending)).catch(() => {});
  }, []);

  const show = (v) => (stats ? v : "…");
  const rows = stats && [
    ["Active Senior Citizen IDs", stats.activeSeniorIds],
    ["Active PWD IDs", stats.activePwdIds],
    ["Registrations waiting for review", stats.pendingRegistrations],
    ["Registrations not approved", stats.rejectedRegistrations],
    ["IDs revoked", stats.revokedRegistrations],
    ["Discounts logged by establishments", stats.discountsLogged],
    ["Total discount given", peso(stats.totalDiscountGiven)],
    ["Tax claims approved", `${stats.claimsApproved} (${peso(stats.approvedClaimsTotal)})`],
    ["Account requests waiting", accessWaiting ?? "…"],
  ];

  return (
    <>
      <div className="metric-grid">
        <Metric
          label="Active IDs"
          value={show(stats && stats.activeSeniorIds + stats.activePwdIds)}
          note="Senior Citizen and PWD"
          icon={Users}
        />
        <Metric label="Establishments" value={show(stats?.establishments)} note="Registered accounts" icon={Store} />
        <Metric label="Claims for review" value={show(stats?.claimsAwaitingReview)} note="Waiting for a decision" icon={FileCheck2} />
      </div>

      <div className="content-card">
        <div className="card-heading">
          <div>
            <span className="eyebrow">OVERSIGHT</span>
            <h2>System activity</h2>
          </div>
          <button className="button primary small" onClick={() => setTab("Tax Claims")}>
            <FileCheck2 size={17} /> Review claims
          </button>
        </div>
        <p className="muted">Totals only. Personal and disability details never appear on this page.</p>
        {error && <p className="form-error" role="alert">{error}</p>}
        {!stats && !error && <p className="muted">Loading…</p>}
        {rows && rows.map(([label, value]) => (
          <div className="oversight-row" key={label}>
            <span>{label}</span>
            <b>{value}</b>
          </div>
        ))}
      </div>
    </>
  );
}

const CLAIM_FILTERS = [
  ["SUBMITTED", "Pending"],
  ["APPROVED", "Approved"],
  ["REJECTED", "Not approved"],
  ["ALL", "All"],
];

function AdminClaims() {
  const [filter, setFilter] = useState("SUBMITTED");
  const [page, setPage] = useState(0);
  const [data, setData] = useState(null);
  const [error, setError] = useState("");
  const [open, setOpen] = useState(null);
  const [flash, setFlash] = useState("");

  function load() {
    setError("");
    const params = new URLSearchParams({ page, size: 10 });
    if (filter !== "ALL") params.set("status", filter);
    api(`/tax-claims?${params}`).then(setData).catch((err) => setError(err.message));
  }
  useEffect(load, [filter, page]);

  return (
    <div className="content-card">
      <span className="eyebrow">TAX RELIEF</span>
      <h2>Tax claims</h2>
      <p className="muted">
        Establishments claim back the discounts they gave to Senior Citizens and PWDs. Approve a claim
        once you are satisfied with it, or reject it with a reason so the shop can fix and refile.
      </p>

      <div className="filter-chips" role="group" aria-label="Filter by status">
        {CLAIM_FILTERS.map(([value, label]) => (
          <button
            key={value}
            className={filter === value ? "chip active" : "chip"}
            onClick={() => { setFilter(value); setPage(0); setFlash(""); }}
          >
            {label}
          </button>
        ))}
      </div>

      {flash && (
        <div className="demo-banner">
          <span><BadgeCheck size={17} /> {flash}</span>
          <button onClick={() => setFlash("")} aria-label="Dismiss">×</button>
        </div>
      )}
      {error && <p className="form-error" role="alert">{error}</p>}
      {!data && !error && <p className="muted">Loading claims…</p>}
      {data && data.content.length === 0 && (
        <p className="muted">
          {filter === "SUBMITTED" ? "No claims are waiting for review." : "No claims match this filter."}
        </p>
      )}

      {data && data.content.length > 0 && (
        <div className="table-wrap">
          <table>
            <thead>
              <tr>
                <th>Establishment</th>
                <th>Submitted</th>
                <th>Discounts</th>
                <th>Total claimed</th>
                <th>Status</th>
                <th>Action</th>
              </tr>
            </thead>
            <tbody>
              {data.content.map((c) => (
                <tr key={c.id}>
                  <td data-label="Establishment"><b>{c.establishmentName}</b></td>
                  <td data-label="Submitted">{formatDate(c.submittedAt)}</td>
                  <td data-label="Discounts">{c.transactionCount}</td>
                  <td data-label="Total claimed"><b>{peso(c.totalDiscount)}</b></td>
                  <td data-label="Status"><StatusPill status={c.status} /></td>
                  <td>
                    <button className="table-action" onClick={() => setOpen(c)}>
                      {c.status === "SUBMITTED" ? "Review" : "View"}
                    </button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}

      {data && data.totalPages > 1 && (
        <div className="pager">
          <button className="button secondary small" disabled={page === 0} onClick={() => setPage(page - 1)}>
            Previous
          </button>
          <span className="muted">Page {page + 1} of {data.totalPages}</span>
          <button
            className="button secondary small"
            disabled={page + 1 >= data.totalPages}
            onClick={() => setPage(page + 1)}
          >
            Next
          </button>
        </div>
      )}

      {open && (
        <ClaimDialog
          claim={open}
          onClose={() => setOpen(null)}
          onDone={(message) => {
            setOpen(null);
            setFlash(message);
            load();
          }}
        />
      )}
    </div>
  );
}

function ClaimDialog({ claim, onClose, onDone }) {
  const [mode, setMode] = useState(null); // "reject" | null
  const [confirmApprove, setConfirmApprove] = useState(false);
  const [reason, setReason] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

  useEffect(() => {
    const onKey = (e) => e.key === "Escape" && onClose();
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [onClose]);

  async function act(kind) {
    setBusy(true);
    setError("");
    try {
      await api(`/tax-claims/${claim.id}/${kind}`, {
        method: "POST",
        body: kind === "approve" ? undefined : { reason: reason.trim() },
      });
      onDone(`${kind === "approve" ? "Approved" : "Rejected"} the claim from ${claim.establishmentName}.`);
    } catch (err) {
      setError(err.message);
      setConfirmApprove(false);
      setBusy(false);
    }
  }

  return (
    <div className="modal-backdrop" onClick={onClose}>
      <div className="modal" role="dialog" aria-modal="true" aria-labelledby="claim-title" onClick={(e) => e.stopPropagation()}>
        <div className="card-heading">
          <div>
            <span className="eyebrow">TAX CLAIM</span>
            <h2 id="claim-title">{claim.establishmentName}</h2>
          </div>
          <button className="icon-button" onClick={onClose} aria-label="Close"><X size={18} /></button>
        </div>
        <div className="detail-list">
          <div className="oversight-row"><span>Status</span><StatusPill status={claim.status} /></div>
          <div className="oversight-row"><span>Submitted</span><b>{formatDateTime(claim.submittedAt)}</b></div>
          <div className="oversight-row"><span>Discounts included</span><b>{claim.transactionCount}</b></div>
          <div className="oversight-row"><span>Total claimed</span><b>{peso(claim.totalDiscount)}</b></div>
          {claim.reviewedAt && (
            <div className="oversight-row"><span>Reviewed</span><b>{formatDateTime(claim.reviewedAt)}</b></div>
          )}
          {claim.reason && <div className="oversight-row"><span>Reason</span><b>{claim.reason}</b></div>}
        </div>

        {mode === "reject" && (
          <div>
            <label className="field-label" htmlFor="claim-reason">Reason for rejecting (the shop will see this)</label>
            <textarea id="claim-reason" rows={3} maxLength={500} value={reason} onChange={(e) => setReason(e.target.value)} autoFocus />
          </div>
        )}
        {error && <p className="form-error" role="alert">{error}</p>}

        {confirmApprove && (
          <ConfirmDialog
            title="Approve this claim?"
            confirmLabel="Yes, approve"
            busy={busy}
            onConfirm={() => act("approve")}
            onCancel={() => setConfirmApprove(false)}
          >
            <p>
              {claim.establishmentName} will be cleared to claim {peso(claim.totalDiscount)} in tax relief
              for {claim.transactionCount} discount{claim.transactionCount === 1 ? "" : "s"}. This cannot be undone.
            </p>
          </ConfirmDialog>
        )}

        {claim.status === "SUBMITTED" && (
          <div className="btn-row">
            {!mode && (
              <>
                <button className="button primary" disabled={busy} onClick={() => setConfirmApprove(true)}>
                  {busy ? "Approving..." : "Approve claim"}
                </button>
                <button className="button danger" disabled={busy} onClick={() => setMode("reject")}>Reject…</button>
              </>
            )}
            {mode === "reject" && (
              <>
                <button className="button danger solid" disabled={busy || reason.trim() === ""} onClick={() => act("reject")}>
                  {busy ? "Saving..." : "Confirm rejection"}
                </button>
                <button className="button secondary" disabled={busy} onClick={() => { setMode(null); setReason(""); setError(""); }}>
                  Cancel
                </button>
              </>
            )}
          </div>
        )}
      </div>
    </div>
  );
}

function ShopTaxClaims() {
  const [unclaimed, setUnclaimed] = useState(null);
  const [claims, setClaims] = useState(null);
  const [error, setError] = useState("");
  const [confirming, setConfirming] = useState(false);
  const [busy, setBusy] = useState(false);
  const [flash, setFlash] = useState("");

  function load() {
    setError("");
    Promise.all([api("/tax-claims/unclaimed"), api("/tax-claims/mine?page=0&size=20")])
      .then(([u, c]) => {
        setUnclaimed(u);
        setClaims(c.content);
      })
      .catch((err) => setError(err.message));
  }
  useEffect(load, []);

  async function file() {
    setBusy(true);
    setError("");
    try {
      const claim = await api("/tax-claims", { method: "POST" });
      setFlash(`Filed a claim for ${claim.transactionCount} discounts totaling ${peso(claim.totalDiscount)}.`);
      setConfirming(false);
      load();
    } catch (err) {
      setError(err.message);
    } finally {
      setBusy(false);
    }
  }

  return (
    <>
      <div className="content-card">
        <span className="eyebrow">TAX RELIEF</span>
        <h2>Claim your discounts</h2>
        <p className="muted">
          Discounts you gave to Senior Citizens and PWDs can be claimed as tax relief. Filing a claim
          sends all of your unclaimed discounts to the government for review.
        </p>

        {flash && (
          <div className="demo-banner">
            <span><BadgeCheck size={17} /> {flash}</span>
            <button onClick={() => setFlash("")} aria-label="Dismiss">×</button>
          </div>
        )}
        {error && <p className="form-error" role="alert">{error}</p>}

        {unclaimed && (
          <p className="discount-preview">
            Ready to claim: <b>{unclaimed.count}</b> discount{unclaimed.count === 1 ? "" : "s"} totaling{" "}
            <b>{peso(unclaimed.totalDiscount)}</b>
          </p>
        )}

        <div className="btn-row">
          {!confirming && (
            <button
              className="button primary"
              disabled={!unclaimed || unclaimed.count === 0}
              onClick={() => setConfirming(true)}
            >
              <FileCheck2 size={17} /> File tax claim
            </button>
          )}
          {confirming && (
            <>
              <button className="button primary" disabled={busy} onClick={file}>
                {busy ? "Filing..." : `Confirm: claim ${peso(unclaimed.totalDiscount)}`}
              </button>
              <button className="button secondary" disabled={busy} onClick={() => setConfirming(false)}>
                Cancel
              </button>
            </>
          )}
        </div>
      </div>

      <div className="content-card">
        <span className="eyebrow">CLAIM HISTORY</span>
        <h2>Your claims</h2>
        {!claims && !error && <p className="muted">Loading…</p>}
        {claims && claims.length === 0 && <p className="muted">You have not filed any claims yet.</p>}
        {claims && claims.length > 0 && (
          <div className="table-wrap">
            <table>
              <thead>
                <tr>
                  <th>Submitted</th>
                  <th>Discounts</th>
                  <th>Total claimed</th>
                  <th>Status</th>
                  <th>Note</th>
                </tr>
              </thead>
              <tbody>
                {claims.map((c) => (
                  <tr key={c.id}>
                    <td data-label="Submitted">{formatDate(c.submittedAt)}</td>
                    <td data-label="Discounts">{c.transactionCount}</td>
                    <td data-label="Total claimed"><b>{peso(c.totalDiscount)}</b></td>
                    <td data-label="Status"><StatusPill status={c.status} /></td>
                    <td data-label="Note">
                      {c.status === "REJECTED" ? `Rejected: ${c.reason}. The discounts can be filed again.` : "—"}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </div>
    </>
  );
}

export default App;
