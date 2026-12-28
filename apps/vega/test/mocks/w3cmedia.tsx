import React, {useEffect} from 'react';
import {View} from 'react-native';

export class VideoPlayer {}
export class MediaSource {}

/** The surface of the video, created as soon as it is shown. */
export const KeplerVideoSurfaceView = ({onSurfaceViewCreated}: {onSurfaceViewCreated: (handle: string) => void}) => {
  useEffect(() => {
    onSurfaceViewCreated('surface');
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);
  return <View />;
};
