// Stand-in for '@clerk/nextjs/server' when DEV_NO_CLERK=1 under `next dev`. See next.config.ts.
import { NextResponse } from 'next/server';

export const auth = async () => ({ userId: 'dev_user' });
export const currentUser = async () => ({ id: 'dev_user', firstName: 'Dev', lastName: 'User' });
export const verifyToken = async () => ({ sub: 'dev_user' });
export const clerkMiddleware = (_handler?: unknown) => () => NextResponse.next();
export const createRouteMatcher = (_routes: string[]) => () => true;
