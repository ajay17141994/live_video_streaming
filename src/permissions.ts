import {PermissionsAndroid, Platform} from 'react-native';

function granted(result: string): boolean {
  return result === PermissionsAndroid.RESULTS.GRANTED;
}

export async function ensureNotifications(): Promise<boolean> {
  if (Platform.OS !== 'android') {
    return false;
  }
  if (typeof Platform.Version === 'number' && Platform.Version < 33) {
    return true;
  }
  const result = await PermissionsAndroid.request(
    PermissionsAndroid.PERMISSIONS.POST_NOTIFICATIONS,
  );
  return granted(result);
}

export async function ensureCallPermissions(): Promise<boolean> {
  const result = await PermissionsAndroid.requestMultiple([
    PermissionsAndroid.PERMISSIONS.CAMERA,
    PermissionsAndroid.PERMISSIONS.RECORD_AUDIO,
  ]);
  return (
    granted(result[PermissionsAndroid.PERMISSIONS.CAMERA]) &&
    granted(result[PermissionsAndroid.PERMISSIONS.RECORD_AUDIO])
  );
}

export async function ensureDiscoveryPermission(): Promise<boolean> {
  if (typeof Platform.Version === 'number' && Platform.Version >= 33) {
    const result = await PermissionsAndroid.request(
      PermissionsAndroid.PERMISSIONS.NEARBY_WIFI_DEVICES,
    );
    return granted(result);
  }
  const result = await PermissionsAndroid.request(
    PermissionsAndroid.PERMISSIONS.ACCESS_FINE_LOCATION,
  );
  return granted(result);
}
