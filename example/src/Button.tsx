import { useMemo } from 'react'
import { TapGestureRecognizer, Text, View } from 'nitro-ui-renderer'

interface ButtonProps {
  title: string
  onPress: () => void
}

export function Button({ title, onPress }: ButtonProps) {
  const gestures = useMemo(() => {
    const tap = new TapGestureRecognizer()
    tap.onTap = onPress
    return [tap]
  }, [onPress])
  return (
    <View
      gestureRecognizers={gestures}
      style={{ cornerRadius: 12, background: 0x007affff }}
      layout={{ marginTop: 12, paddingVertical: 12, paddingHorizontal: 16, alignItems: 'center' }}
    >
      <Text color="white" fontWeight="semibold" numberOfLines={1} iosRenderer="core-text">
        {title}
      </Text>
    </View>
  )
}
