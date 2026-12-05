import type { ReactNode } from 'react'
import { Text, View } from 'nitro-ui-renderer'

interface SectionProps {
  title: string
  color: string
  children: ReactNode
}

export function Section({ title, color, children }: SectionProps) {
  return (
    <View layout={{ marginTop: 28 }}>
      <Text fontSize={20} fontWeight="semibold" color={color}>
        {title}
      </Text>
      {children}
    </View>
  )
}
