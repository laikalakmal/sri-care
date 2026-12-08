import React, { useEffect } from "react";
import "./portal.css";

const sections = [
  { path: "/account", title: "Account", detail: "Sign-in and account management are pending." },
  { path: "/services", title: "Services", detail: "Telecom service management is pending." },
  { path: "/bills", title: "Billing", detail: "Billing will open here once the shared gateway is connected." },
];

export default function PortalShell({ path }) {
  const section = sections.find((item) => item.path === path);

  useEffect(() => {
    document.title = section ? `${section.title} | Sri-Care` : "Sri-Care";
  }, [section]);

  return <>
    <header className="demo-header portal-header">
      <nav aria-label="Main navigation">
        <a href="/" aria-current={path === "/" ? "page" : undefined}>Sri-Care</a>
        {sections.map(({ path: destination, title }) => (
          <a key={destination} href={destination} aria-current={path === destination ? "page" : undefined}>{title}</a>
        ))}
      </nav>
    </header>
    <main className="portal-shell">
      <h1>{section?.title ?? "Sri-Care self-service"}</h1>
      {section ? <p>{section.detail}</p> : <p>Choose Account, Services, or Billing to view the portal sections.</p>}
    </main>
  </>;
}
