'use client';

// Stand-in for '@clerk/nextjs' when DEV_NO_CLERK=1 under `next dev`. See next.config.ts.
import type { ReactNode } from 'react';

const user = {
  id: 'dev_user',
  firstName: 'Dev',
  lastName: 'User',
  fullName: 'Dev User',
  username: 'dev',
  imageUrl: '',
  primaryEmailAddress: { emailAddress: 'dev@localhost' },
  emailAddresses: [{ emailAddress: 'dev@localhost' }],
};

const authState = {
  isLoaded: true,
  isSignedIn: true,
  userId: user.id,
  getToken: async () => null,
};
const userState = { isLoaded: true, isSignedIn: true, user };
const clerk = { signOut: async () => {}, openUserProfile: () => {}, client: null };

export const ClerkProvider = ({ children }: { children: ReactNode; localization?: unknown }) => <>{children}</>;
export const SignIn = () => <p>Clerk is off for local testing.</p>;
export const SignUp = SignIn;
export const useAuth = () => authState;
export const useUser = () => userState;
export const useClerk = () => clerk;
