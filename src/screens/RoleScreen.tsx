import {StyleSheet, View} from 'react-native';
import {Button, Screen, Title} from '../components/Ui';
import {space} from '../theme';

export function RoleScreen({
  onHost,
  onClient,
}: {
  onHost: () => void;
  onClient: () => void;
}) {
  return (
    <Screen>
      <View style={styles.grow}>
        <Title
          kicker="LanCall"
          title="A call that never leaves the room."
          body="Two Android phones on the same Wi-Fi or hotspot. One hosts the room. The other joins it. Video and audio go directly between them."
        />
      </View>
      <View style={styles.actions}>
        <Button label="Host a room" onPress={onHost} />
        <Button label="Join a room" kind="ghost" onPress={onClient} />
      </View>
    </Screen>
  );
}

const styles = StyleSheet.create({
  grow: {flex: 1, justifyContent: 'flex-end'},
  actions: {gap: space.sm},
});
