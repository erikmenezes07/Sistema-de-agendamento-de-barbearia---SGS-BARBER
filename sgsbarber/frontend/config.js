window.SGS_CONFIG = {
  API_BASE_URL: ["5500", "3000"].includes(window.location.port)
    ? `${window.location.protocol}//${window.location.hostname}:8080`
    : window.location.origin,
  USE_API: true,
  STORAGE_PREFIX: "sgs_v4_",
  DEFAULT_DATE: new Date().toISOString().slice(0, 10)
};
