import { Text, View } from 'nitro-ui-renderer'

interface RowProps {
  label: string
  value: string
  color: string
}

/** One labelled reading, such as "Latitude 37.33182". */
export function Row({ label, value, color }: RowProps) {
  return (
    <View layout={{ flexDirection: 'row', justifyContent: 'space-between', marginTop: 6 }}>
      <Text color={0x666666ff} numberOfLines={1} iosRenderer="core-text">
        {label}
      </Text>
      <Text color={color} numberOfLines={1} iosRenderer="core-text">
        {value}
      </Text>
    </View>
  )
}
