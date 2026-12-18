import React, { useEffect } from "react";
import "./portal.css";

const sections = [
  { path: "/account", title: "Account", detail: "Sign-in and account management are pending." },
  { path: "/services", title: "Services", detail: "Telecom service management is pending." },
  { path: "/bills", title: "Billing", detail: "Billing will open here once the shared gateway is connected." },
];

const extras = [
  { path: "/alerts", title: "Alerts" },
  { path: "/chat", title: "Chat" },
];

export default function PortalShell({ path, children, showAlerts = false }) {
  const sectionPath = path.startsWith("/bills/") ? "/bills" : path;
  const navigation = showAlerts ? [...sections, ...extras] : sections;
  const section = navigation.find((item) => item.path === sectionPath);

  useEffect(() => {
    document.title = path === "/login" ? "Sign in | Sri-Care" : section ? `${section.title} | Sri-Care` : "Sri-Care";
  }, [path, section]);

  return <>
    <header className="demo-header portal-header">
      <nav aria-label="Main navigation">
        <a href="/" aria-current={path === "/" ? "page" : undefined}>Sri-Care</a>
        {navigation.map(({ path: destination, title }) => (
          <a key={destination} href={destination} aria-current={sectionPath === destination ? "page" : undefined}>{title}</a>
        ))}
      </nav>
    </header>
    <main className="portal-shell">
      {children ?? <>
        <h1>{section?.title ?? "Sri-Care self-service"}</h1>
        {section ? <p>{section.detail}</p> : <p>{showAlerts
          ? "Choose Account, Services, Billing, Alerts, or Chat."
          : "Choose Account, Services, or Billing to view the portal sections."}</p>}
      </>}
    </main>
  </>;
}
