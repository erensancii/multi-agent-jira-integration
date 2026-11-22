const backend = process.env.BACKEND_ORIGIN ?? "http://localhost:8080";

export default {
  async rewrites() {
    return [
      { source: "/api/:path*", destination: backend + "/api/:path*" },
      { source: "/health", destination: backend + "/actuator/health" },
    ];
  },
};
