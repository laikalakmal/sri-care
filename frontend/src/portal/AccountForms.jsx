import React, { useState } from "react";
import { portalRequest } from "./portalApi.js";

async function post(path, values) {
  return portalRequest(path, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(values),
  });
}

function NewPasswordFields() {
  return <>
    <label htmlFor="new-password">New password</label>
    <input id="new-password" name="password" type="password" autoComplete="new-password" minLength={12} required />
    <label htmlFor="confirm-password">Confirm new password</label>
    <input id="confirm-password" name="confirmation" type="password" autoComplete="new-password" required />
  </>;
}

function confirmedPassword(values) {
  if (values.password !== values.confirmation) throw new Error("The new passwords do not match.");
  return values.password;
}

export function VerificationForm({ registration }) {
  const base = registration ? "/api/auth/register" : "/api/auth/password/reset";
  const title = registration ? "Register for Sri-Care" : "Reset your password";
  const [request, setRequest] = useState(null);
  const [demoCode, setDemoCode] = useState(null);
  const [pending, setPending] = useState(false);
  const [error, setError] = useState("");
  const [completed, setCompleted] = useState(false);

  async function perform(action) {
    setPending(true);
    setError("");
    try {
      await action();
    } catch (failure) {
      setError(failure.message);
    } finally {
      setPending(false);
    }
  }

  function start(event) {
    event.preventDefault();
    const phoneNumber = new FormData(event.currentTarget).get("phoneNumber");
    perform(async () => {
      setDemoCode(null);
      setRequest(await post(base + "/start", { phoneNumber }));
    });
  }

  function finish(event) {
    event.preventDefault();
    const values = Object.fromEntries(new FormData(event.currentTarget));
    perform(async () => {
      await post(base + "/complete", { requestId: request.requestId, code: values.code, password: confirmedPassword(values) });
      setDemoCode(null);
      setCompleted(true);
    });
  }

  if (completed) return <section className="portal-account">
    <h1>{title}</h1>
    <p role="status">{registration ? "Your account is ready." : "Your password was reset and your previous sessions were signed out."}</p>
    <a href="/login">Sign in</a>
  </section>;

  return <section className="portal-account">
    <h1>{title}</h1>
    <form onSubmit={start}>
      <label htmlFor="subscriber-phone">Sri Tel phone number</label>
      <input id="subscriber-phone" name="phoneNumber" type="tel" autoComplete="tel" maxLength={40} required />
      <button disabled={pending}>{request ? "Resend code" : "Send verification code"}</button>
    </form>
    {request && <>
      <p role="status">{request.message}</p>
      <button type="button" disabled={pending} onClick={() => perform(async () => {
        const sms = await portalRequest("/api/demo/sms/" + request.requestId);
        setDemoCode(sms.code);
      })}>Open demo SMS inbox</button>
      {demoCode && <p role="status">Demo verification code <strong>{demoCode}</strong></p>}
      <form onSubmit={finish}>
        <label htmlFor="verification-code">Verification code</label>
        <input id="verification-code" name="code" inputMode="numeric" autoComplete="one-time-code" pattern="[0-9]{6}" required />
        <NewPasswordFields />
        <button disabled={pending}>{registration ? "Create account" : "Reset password"}</button>
      </form>
    </>}
    {error && <p role="alert">{error}</p>}
    <p><a href="/login">Back to sign-in</a></p>
  </section>;
}

export function ChangePassword() {
  const [pending, setPending] = useState(false);
  const [error, setError] = useState("");

  async function submit(event) {
    event.preventDefault();
    const values = Object.fromEntries(new FormData(event.currentTarget));
    setPending(true);
    setError("");
    try {
      await post("/api/auth/password/change", { currentPassword: values.currentPassword, password: confirmedPassword(values) });
      window.location.replace("/login?password=changed");
    } catch (failure) {
      setError(failure.message);
      setPending(false);
    }
  }

  return <section>
    <h2>Change password</h2>
    <p>Changing your password signs you out on all devices.</p>
    <form onSubmit={submit}>
      <label htmlFor="current-password">Current password</label>
      <input id="current-password" name="currentPassword" type="password" autoComplete="current-password" required />
      <NewPasswordFields />
      <button disabled={pending}>Change password</button>
    </form>
    {error && <p role="alert">{error}</p>}
  </section>;
}
