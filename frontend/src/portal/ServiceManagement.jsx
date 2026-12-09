import React, { useEffect, useState } from "react";
import { customerRequest } from "./portalApi.js";

function ServiceCard({ service, update }) {
  const [saving, setSaving] = useState(false);
  const [feedback, setFeedback] = useState("");
  const [error, setError] = useState("");
  const pending = service.status === "PENDING";
  const desired = pending ? service.requestedActive : !service.active;

  async function change() {
    setSaving(true);
    setError("");
    setFeedback("");
    try {
      const updated = await customerRequest(`/api/services/${encodeURIComponent(service.serviceId)}`, {
        method: "PUT",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ active: desired }),
      });
      update(updated);
      if (updated.status !== "PENDING") {
        setFeedback(updated.active ? "Roaming is now active." : "Roaming is now inactive.");
      }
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
    } finally {
      setSaving(false);
    }
  }

  return <article className="portal-service">
    <h2>{service.name}</h2>
    <p>Current status <strong>{service.active ? "Active" : "Inactive"}</strong></p>
    {pending && <p role="status">Waiting for the provider to confirm {desired ? "activation" : "deactivation"}.</p>}
    <button type="button" disabled={saving} onClick={change}>
      {saving ? "Contacting provider…" : pending ? "Retry request" : desired ? "Activate" : "Deactivate"}
    </button>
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
  </section>;
}
