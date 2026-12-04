/**
 * Copyright (c) 2013-Now https://jeesite.com All rights reserved.
 * No deletion without permission, or be held responsible to law.
 * @author ThinkGem
 */
export const linesInputProps = {
  // 绑定值：多条内容按 separator 拼接成一个字符串
  value: { type: String, default: '' },
  // 分隔符：默认英文逗号（保存时以逗号拼接），可传 ';'、'\n' 等任意字符
  separator: { type: String, default: ',' },
  placeholder: { type: String, default: '' },
  maxlength: { type: Number, default: 200 },
  // 至少保留几行
  min: { type: Number, default: 1 },
  // 最多允许几行
  max: { type: Number, default: 20 },
  addText: { type: String, default: '' },
  removeText: { type: String, default: '' },
  upText: { type: String, default: '' },
  disabled: { type: Boolean, default: false },
};
