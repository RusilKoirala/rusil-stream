import { NextResponse } from 'next/server';
import { createDeviceCode } from '@/lib/device-auth';

/**
 * POST /api/device-auth/generate
 * 
 * Generate a new device code for TV device authentication.
 * No auth required — the TV device isn't authenticated yet.
 * 
 * Body (optional): { holdsToken: true } to receive the token now and poll with it
 * Returns: { code, expiresIn } and, with holdsToken, { deviceToken }
 */
export async function POST(request: Request) {
  try {
    const body = await request.json().catch(() => null);
    const holdsToken = body?.holdsToken === true;
    const result = await createDeviceCode(holdsToken);

    return NextResponse.json({
      code: result.code,
      expiresIn: result.expiresIn,
      ...(holdsToken && { deviceToken: result.deviceToken }),
    }, { status: 200 });
  } catch (error) {
    console.error('Error generating device code:', error);
    return NextResponse.json(
      {
        error: 'INTERNAL_ERROR',
        message: 'Failed to generate device code',
        timestamp: new Date().toISOString(),
      },
      { status: 500 }
    );
  }
}
