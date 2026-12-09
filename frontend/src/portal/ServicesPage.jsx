import React, { useEffect, useState } from "react";
import { portalRequest, signInUrl } from "./portalApi.js";

export default function ServicesPage() {
  const [service, setService] = useState(null);
  const [busy, setBusy] = useState(true);
  const [message, setMessage] = useState("");
  const [error, setError] = useState("");

  function report(failure) {
    if (failure.status === 401) window.location.replace(signInUrl());
    else setError(failure.status === 409 ? "A different change is pending. Refresh and retry that change." : failure.message);
  }

  async function refresh(signal) {
    setError("");
    setBusy(true);
    try {
      const [current] = await portalRequest("/api/services", { signal });
      setService(current);
      setMessage("");
    } catch (failure) {
      if (!signal?.aborted) report(failure);
    } finally {
      if (!signal?.aborted) setBusy(false);
    }
  }

  useEffect(() => {
    const request = new AbortController();
    refresh(request.signal);
    return () => request.abort();
  }, []);

  async function change(active) {
    setBusy(true);
    setError("");
    setMessage("");
    try {
      const current = await portalRequest("/api/services/" + encodeURIComponent(service.serviceId), {
        method: "PUT",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ active }),
      });
      setService(current);
      if (current.pendingActive == null) {
        setMessage(current.active ? "Roaming is active." : "Roaming is inactive.");
      }
    } catch (failure) {
      report(failure);
    } finally {
      setBusy(false);
    }
  }

  const pending = service?.pendingActive != null;
  return <section className="portal-account">
    <h1>Services</h1>
    {service && <section>
      <h2>{service.name}</h2>
      <p>Confirmed status <strong>{service.active ? "Active" : "Inactive"}</strong></p>
      {pending && <p role="status">{service.pendingActive ? "Activation pending." : "Deactivation pending."} Retry to confirm the change.</p>}
      <button type="button" disabled={busy} onClick={() => change(service.pendingActive ?? !service.active)}>
        {pending ? "Retry change" : service.active ? "Deactivate roaming" : "Activate roaming"}
      </button>
    </section>}
    {busy && <p role="status">Checking service status…</p>}
    {message && <p role="status">{message}</p>}
    {error && <p role="alert">{error}</p>}
    <p><button type="button" disabled={busy} onClick={() => refresh()}>Refresh status</button></p>
  </section>;
}
