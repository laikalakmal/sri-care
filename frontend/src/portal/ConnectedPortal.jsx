import React, { useEffect, useState } from "react";
import PortalShell from "./PortalShell.jsx";
import ServiceManagement from "./ServiceManagement.jsx";
import Alerts from "./Alerts.jsx";
import Chat from "./Chat.jsx";
import { ChangePassword, VerificationForm } from "./AccountForms.jsx";
import { portalRequest, postJson, signInDestination, signInUrl } from "./portalApi.js";

function SignIn() {
  const [pending, setPending] = useState(false);
  const [error, setError] = useState("");

  async function signIn(event) {
    event.preventDefault();
    const credentials = Object.fromEntries(new FormData(event.currentTarget));
    setPending(true);
    setError("");
    try {
      await postJson("/api/auth/login", credentials);
      window.location.replace(signInDestination());
    } catch (failure) {
      setError(failure.message);
      setPending(false);
    }
  }

  return <section className="portal-account">
    <h1>Sign in to Sri-Care</h1>
    {new URLSearchParams(location.search).get("password") === "changed" &&
      <p role="status">Your password was changed. Sign in with your new password.</p>}
    <form onSubmit={signIn}>
      <label htmlFor="identifier">Customer ID or phone number</label>
      <input id="identifier" name="identifier" autoComplete="username" required maxLength={64} />
      <label htmlFor="password">Password</label>
      <input id="password" name="password" type="password" autoComplete="current-password" required />
      <button disabled={pending} type="submit">{pending ? "Signing in…" : "Sign in"}</button>
    </form>
    {error && <p role="alert">{error}</p>}
    <p><a href="/register">Create an account</a> · <a href="/password/reset">Forgot your password?</a></p>
  </section>;
}

function Account({ customerId }) {
  const [pending, setPending] = useState(false);
  const [error, setError] = useState("");

  async function logout() {
    setPending(true);
    setError("");
    try {
      await portalRequest("/api/auth/logout", { method: "POST" });
      window.location.replace("/login");
    } catch (failure) {
      if (failure.status === 401) {
        window.location.replace("/login");
        return;
      }
      setError(failure.message);
      setPending(false);
    }
  }

  return <section className="portal-account">
    <h1>Your account</h1>
    <p>Signed in as <strong>{customerId}</strong></p>
    <button disabled={pending} onClick={logout}>{pending ? "Signing out…" : "Sign out"}</button>
    {error && <p role="alert">{error}</p>}
    <ChangePassword />
  </section>;
}

export default function ConnectedPortal({ path, billing }) {
  const [session, setSession] = useState({ loading: true });
  const login = path === "/login";
  const verification = path === "/register" || path === "/password/reset";
  const billingPage = path === "/bills" || path.startsWith("/bills/");
  const gated = billingPage || path === "/account" || path === "/services" || path === "/alerts" || path === "/chat";

  useEffect(() => {
    const controller = new AbortController();
    portalRequest("/api/auth/me", { signal: controller.signal }).then(
      (customer) => {
        if (controller.signal.aborted) return;
        if (login) window.location.replace(signInDestination());
        else if (verification) window.location.replace("/account");
        else setSession({ customer });
      },
      (error) => {
        if (controller.signal.aborted) return;
        if (error.status === 401) {
          if (gated) window.location.replace(signInUrl());
          else setSession({});
        } else {
          setSession({ error: error.message });
        }
      },
    );
    return () => controller.abort();
  }, [gated, login, verification]);

  let content;
  if (session.loading) content = <p role="status">Checking your session…</p>;
  else if (session.error) content = <p role="alert">{session.error}</p>;
  else if (login) content = <SignIn />;
  else if (verification) content = <VerificationForm registration={path === "/register"} />;
  else if (billingPage) content = billing;
  else if (path === "/services") content = <ServiceManagement />;
  else if (path === "/alerts") content = <Alerts />;
  else if (path === "/chat") content = <Chat />;
  else if (path === "/account") content = <Account customerId={session.customer.customerId} />;

  return <PortalShell path={path} showAlerts>{content}</PortalShell>;
}
