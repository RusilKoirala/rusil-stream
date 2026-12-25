import { NextRequest, NextResponse } from 'next/server';
import { claimDeviceToken, findByCode, findByDeviceToken, removeDevice } from '@/lib/device-auth';

/**
 * GET /api/device-auth/status?code={code}
 * 
 * Poll for device code activation status. Devices that already hold their token
 * send it as x-device-token instead of the code.
 * Called by the TV app while waiting for the user to activate the code.
 * No auth required — the TV device doesn't have a token yet.
 * 
 * Returns:
 *   { status: "pending" }                          — waiting for activation
 *   { status: "activated", token: "dtk_..." }      — code was activated
 *   { status: "expired" }                          — code expired or not found
 */
export async function GET(request: NextRequest) {
  try {
    const deviceToken = request.headers.get('x-device-token');
    if (deviceToken) {
      const device = await findByDeviceToken(deviceToken);
      const waiting = device?.status === 'pending' && device.expiresAt && new Date() <= device.expiresAt;
      return NextResponse.json({
        status: device?.status === 'activated' ? 'activated' : waiting ? 'pending' : 'expired',
      });
    }

    const { searchParams } = new URL(request.url);
    const code = searchParams.get('code');

    if (!code || !/^\d{6}$/.test(code)) {
      return NextResponse.json(
        { error: 'VALIDATION_ERROR', message: 'A 6-digit code is required' },
        { status: 400 }
      );
    }

    const doc = await findByCode(code);

    if (!doc || doc.status === 'expired') {
      return NextResponse.json({ status: 'expired' });
    }

    if (doc.status === 'pending') {
      return NextResponse.json({ status: 'pending' });
    }

    if (doc.status === 'activated') {
      const token = await claimDeviceToken(code);
      return NextResponse.json(token ? { status: 'activated', token } : { status: 'expired' });
    }

    return NextResponse.json({ status: 'expired' });
  } catch (error) {
    console.error('Error checking device code status:', error);
    return NextResponse.json(
      { error: 'INTERNAL_ERROR', message: 'Failed to check status' },
      { status: 500 }
    );
  }
}

/**
 * DELETE /api/device-auth/status
 *
 * Sign a device out. The token itself is the proof, so no other auth is needed.
 */
export async function DELETE(request: NextRequest) {
  const deviceToken = request.headers.get('x-device-token');
  if (!deviceToken) {
    return NextResponse.json(
      { error: 'VALIDATION_ERROR', message: 'x-device-token is required' },
      { status: 400 }
    );
  }

  try {
    await removeDevice(deviceToken);
    return new NextResponse(null, { status: 204 });
  } catch (error) {
    console.error('Error unlinking device:', error);
    return NextResponse.json(
      { error: 'INTERNAL_ERROR', message: 'Failed to unlink device' },
      { status: 500 }
    );
  }
}
