import React, { useEffect, useState } from "react";
import DataTopUp from "./DataTopUp.jsx";
import { customerRequest } from "./portalApi.js";

function toneName(service, toneId) {
  return service.tones.find(({ id }) => id === toneId)?.name ?? toneId;
}

function RingInToneControls({ service, saving, change }) {
  const [selection, setSelection] = useState(null);
  const selected = selection ?? service.toneId ?? "";

  async function setTone(event) {
    event.preventDefault();
    if (await change({ active: true, toneId: selected })) setSelection(null);
  }

  return <div className="ring-in-tone-controls">
    <form onSubmit={setTone}>
      <label htmlFor="ring-in-tone">Choose a tone</label>
      <select id="ring-in-tone" value={selected} onChange={(event) => setSelection(event.target.value)}
        disabled={saving} required>
        <option value="" disabled>Select a tone</option>
        {service.tones.map(({ id, name }) => <option key={id} value={id}>{name}</option>)}
      </select>
      <button type="submit" disabled={saving || !selected || selected === service.toneId}>
        {saving ? "Contacting provider…" : service.active ? "Change tone" : "Activate tone"}
      </button>
    </form>
    {service.active && <button type="button" disabled={saving} onClick={async () => {
      if (await change({ active: false })) setSelection(null);
    }}>Remove tone</button>}
  </div>;
}

function ServiceCard({ service, update }) {
  const [saving, setSaving] = useState(false);
  const [feedback, setFeedback] = useState("");
  const [error, setError] = useState("");
  const pending = service.status === "PENDING";
  const ringInTone = service.serviceId === "ring-in-tone";
  const desired = { active: pending ? service.requestedActive : !service.active };
  if (ringInTone && pending && desired.active) desired.toneId = service.requestedToneId;

  async function change(configuration) {
    setSaving(true);
    setError("");
    setFeedback("");
    try {
      const updated = await customerRequest(`/api/services/${encodeURIComponent(service.serviceId)}`, {
        method: "PUT",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(configuration),
      });
      update(updated);
      if (updated.status !== "PENDING") {
        if (ringInTone) {
          setFeedback(updated.active ? `Ring-in tone set to ${toneName(updated, updated.toneId)}.` : "Ring-in tone removed.");
        } else {
          setFeedback(updated.active ? "Roaming is now active." : "Roaming is now inactive.");
        }
      }
      return true;
    } catch (failure) {
      setError(failure.message);
      if (failure.status === 409) {
        try {
          const services = await customerRequest("/api/services");
          const latest = services.find(({ serviceId }) => serviceId === service.serviceId);
          if (latest) update(latest);
        } catch (refreshError) {
          setError(refreshError.message);
        }
      }
      return false;
    } finally {
      setSaving(false);
    }
  }

  return <article className="portal-service">
    <h2>{service.name}</h2>
    {ringInTone && <p>Choose the tone callers hear while waiting for you to answer.</p>}
    <p>Current status <strong>{service.active ? "Active" : "Inactive"}</strong></p>
    {ringInTone && <p>Current tone <strong>{service.active ? toneName(service, service.toneId) : "None"}</strong></p>}
    {pending && <p role="status">{ringInTone
      ? `Waiting for the provider to confirm ${desired.active ? toneName(service, desired.toneId) : "tone removal"}.`
      : `Waiting for the provider to confirm ${desired.active ? "activation" : "deactivation"}.`}</p>}
    {ringInTone && !pending
      ? <RingInToneControls service={service} saving={saving} change={change} />
      : <button type="button" disabled={saving} onClick={() => change(desired)}>
          {saving ? "Contacting provider…" : pending ? "Retry request" : desired.active ? "Activate" : "Deactivate"}
        </button>}
    {feedback && <p role="status">{feedback}</p>}
    {error && <p role="alert">{error}</p>}
  </article>;
}

export default function ServiceManagement() {
  const [services, setServices] = useState(null);
  const [error, setError] = useState("");

  useEffect(() => {
    const controller = new AbortController();
    customerRequest("/api/services", { signal: controller.signal }).then(setServices, (failure) => {
      if (!controller.signal.aborted) setError(failure.message);
    });
    return () => controller.abort();
  }, []);

  function update(service) {
    setServices((current) => current.map((item) => item.serviceId === service.serviceId ? service : item));
  }

  return <section aria-labelledby="services-heading">
    <h1 id="services-heading">Your services</h1>
    {error && <p role="alert">{error}</p>}
    {!services && !error && <p role="status">Loading services…</p>}
    {services?.map((service) => <ServiceCard key={service.serviceId} service={service} update={update} />)}
    <DataTopUp />
  </section>;
}
