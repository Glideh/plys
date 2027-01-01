import React from 'react';
import {FlatList, StyleSheet, View} from 'react-native';
import {LANDSCAPE_WIDTH, POSTER_WIDTH} from './PosterTile';
import {Text} from './Text';
import {color, GUTTER} from './theme';

const GAP = 16;

interface Props<T> {
  title: string;
  items: T[];
  keyOf: (item: T) => string;
  landscape?: boolean;
  renderItem: (item: T, index: number) => React.ReactElement;
  /** After the last tile. */
  footer?: React.ReactElement | null;
  /** As wide as its tiles, up to the whole row, so that short rails can share one. */
  fit?: boolean;
}

/** A titled horizontal row of tiles. */
export function Rail<T>({title, items, keyOf, landscape, renderItem, footer, fit}: Props<T>) {
  const step = (landscape ? LANDSCAPE_WIDTH : POSTER_WIDTH) + GAP;
  return (
    <View style={fit && [styles.fit, {width: 2 * GUTTER + step * items.length - GAP}]}>
      <Text accessibilityRole="header" style={styles.title}>
        {title}
      </Text>
      <FlatList
        contentContainerStyle={styles.content}
        data={items}
        getItemLayout={(_, index) => ({index, length: step, offset: GUTTER + step * index})}
        horizontal
        initialNumToRender={8}
        ItemSeparatorComponent={Gap}
        keyExtractor={keyOf}
        ListFooterComponent={footer}
        renderItem={({item, index}) => renderItem(item, index)}
        showsHorizontalScrollIndicator={false}
      />
    </View>
  );
}

const Gap = () => <View style={{width: GAP}} />;

const styles = StyleSheet.create({
  fit: {maxWidth: '100%'},
  title: {marginBottom: 8, paddingHorizontal: GUTTER, color: color.textStrong, fontSize: 18, fontWeight: '600'},
  content: {paddingHorizontal: GUTTER},
});
