import type { NextConfig } from "next";

// Local testing only: DEV_NO_CLERK=1 swaps Clerk for stubs under `next dev`.
// Builds and deployments always use the real Clerk.
const noClerk = process.env.NODE_ENV === 'development' && process.env.DEV_NO_CLERK === '1';

const nextConfig: NextConfig = {
  turbopack: {
    root: __dirname,
    ...(noClerk && {
      resolveAlias: {
        '@clerk/nextjs': './dev-stubs/clerk.tsx',
        '@clerk/nextjs/server': './dev-stubs/clerk-server.ts',
      },
    }),
  },
  webpack: (webpackConfig) => {
    if (noClerk) {
      webpackConfig.resolve.alias['@clerk/nextjs$'] = `${__dirname}/dev-stubs/clerk.tsx`;
      webpackConfig.resolve.alias['@clerk/nextjs/server$'] = `${__dirname}/dev-stubs/clerk-server.ts`;
    }
    return webpackConfig;
  },
  images: {
    remotePatterns: [
      {
        protocol: 'https',
        hostname: 'wsrv.nl',
      },
      {
        protocol: 'https',
        hostname: 'image.tmdb.org',
      },
      {
        protocol: 'https',
        hostname: 'img.clerk.com',
      },
      {
        protocol: 'https',
        hostname: 'images.clerk.dev',
      },
    ],
  },
};

export default nextConfig;
