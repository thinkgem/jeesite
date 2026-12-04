<template>
  <div :class="getClass">
    <div class="jeesite-cropper-avatar-image-wrapper" :style="getImageWrapperStyle" @click="handleOpenModal">
      <div class="jeesite-cropper-avatar-image-mask" :style="getImageWrapperStyle">
        <Icon
          icon="i-ant-design:cloud-upload-outlined"
          :size="getIconWidth"
          :style="getImageWrapperStyle"
          color="#d6d6d6"
        />
      </div>
      <img :src="sourceValue" v-if="sourceValue" alt="avatar" />
    </div>
    <a-button class="jeesite-cropper-avatar-upload-btn" @click="handleOpenModal" v-if="showBtn" v-bind="btnProps">
      {{ btnText ? btnText : t('component.cropper.selectImage') }}
    </a-button>
    <CopperModal
      @register="register"
      @upload-success="handleUploadSuccess"
      @clear="handleClear"
      :uploadApi="uploadApi"
      :showClear="showClear"
      :value="sourceValue"
    />
  </div>
</template>
<script lang="ts" setup name="CropperAvatar">
  import { computed, CSSProperties, unref, ref, watchEffect, watch, PropType } from 'vue';
  import CopperModal from './CopperModal.vue';
  import { useModal } from '@jeesite/core/components/Modal';
  // import { useMessage } from '@jeesite/core/hooks/web/useMessage';
  import { useI18n } from '@jeesite/core/hooks/web/useI18n';
  import type { ButtonProps } from '@jeesite/core/components/Button';
  import { Icon } from '@jeesite/core/components/Icon';

  const props = defineProps({
    width: { type: [String, Number], default: '200px' },
    value: { type: String },
    showBtn: { type: Boolean, default: true },
    showClear: { type: Boolean, default: false },
    btnProps: { type: Object as PropType<ButtonProps> },
    btnText: { type: String, default: '' },
    uploadApi: {
      type: Function as PropType<({ file, name }: { file: Blob; name: string }) => Promise<void>>,
    },
  });

  const emit = defineEmits(['update:value', 'change', 'clear']);

  const sourceValue = ref(props.value || '');
  const [register, { openModal, closeModal }] = useModal();
  // const { createMessage } = useMessage();
  const { t } = useI18n();

  function handleOpenModal() {
    openModal(true);
  }

  const getClass = computed(() => ['jeesite-cropper-avatar']);

  const getWidth = computed(() => `${props.width}`.replace(/px/, '') + 'px');

  const getIconWidth = computed(() => parseInt(`${props.width}`.replace(/px/, '')) / 2 + 'px');

  const getImageWrapperStyle = computed((): CSSProperties => ({ width: unref(getWidth), height: unref(getWidth) }));

  watchEffect(() => {
    sourceValue.value = props.value || '';
  });

  watch(
    () => sourceValue.value,
    (v: string) => {
      emit('update:value', v);
    },
  );

  function handleUploadSuccess({ source }) {
    sourceValue.value = source;
    emit('change', source);
    // createMessage.success(t('component.cropper.uploadSuccess'));
  }

  // 清除头像，交由父组件处理默认头像及提交参数
  function handleClear() {
    emit('clear');
  }

  defineExpose({ openModal: openModal.bind(null, true), closeModal });
</script>

<style lang="less">
  .jeesite-cropper-avatar {
    display: inline-block;
    text-align: center;

    &-image-wrapper {
      overflow: hidden;
      cursor: pointer;
      background: @component-background;
      border: 1px solid @border-color-base;
      border-radius: 50%;
      margin: 0 auto;

      img {
        width: 100%;
      }
    }

    &-image-mask {
      opacity: 0;
      position: absolute;
      width: inherit;
      height: inherit;
      border-radius: inherit;
      border: inherit;
      background: rgb(0 0 0 / 40%);
      cursor: pointer;
      transition: opacity 0.4s;

      svg {
        margin: auto;
      }
    }

    &-image-mask:hover {
      opacity: 40;
    }

    &-upload-btn {
      margin: 10px auto;
    }
  }
</style>
