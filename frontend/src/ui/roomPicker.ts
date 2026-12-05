import type { LiveRoom } from '../data/live';
import { dateTime } from '../lib/format';
import { remotePicker } from './kit';

export function roomOption(room: Pick<LiveRoom, 'roomId' | 'code' | 'tenantName' | 'roomTypeName' | 'maxPeople' | 'holdUntil'>, detail?: string): [string, string] {
  return [String(room.roomId), [
    room.code, room.tenantName, room.roomTypeName ?? 'Chưa phân loại',
    'Tối đa ' + room.maxPeople + ' người',
    room.holdUntil ? 'Đang giữ đến ' + dateTime(room.holdUntil) : null, detail,
  ].filter(Boolean).join(' · ')];
}

export function optionPicker(options: () => Array<[string, string]>, label: string, initial?: [string, string]) {
  const normalize = (value: string) => value.toLowerCase().normalize('NFD').replace(/\p{M}/gu, '').replace(/đ/g, 'd');
  return remotePicker(async (query) => options().filter(([, name]) => normalize(name).includes(normalize(query))).slice(0, 20),
    { label, placeholder: 'Gõ để tìm…', initial });
}
