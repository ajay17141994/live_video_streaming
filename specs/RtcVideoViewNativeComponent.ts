import type {CodegenTypes, HostComponent, ViewProps} from 'react-native';
import {codegenNativeComponent} from 'react-native';

export interface NativeProps extends ViewProps {
  /** "local" renders the camera capturer. "remote" renders the inbound track. */
  stream?: CodegenTypes.WithDefault<string, 'remote'>;
  mirror?: CodegenTypes.WithDefault<boolean, false>;
}

export default codegenNativeComponent<NativeProps>(
  'RtcVideoView',
) as HostComponent<NativeProps>;
