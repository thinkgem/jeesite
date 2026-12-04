<template>
  <CollapseContainer :title="t('sys.account.basicTab')" :canExpan="false" class="overflow-x-hidden">
    <ARow :gutter="24" class="mt-3">
      <ACol :span="14">
        <BasicForm @register="register" />
      </ACol>
      <ACol :span="10">
        <div class="change-avatar mt-6 text-center">
          <CropperAvatar
            :value="avatar"
            :btnText="t('sys.account.changeAvatar')"
            :btnProps="{ preIcon: 'i-ant-design:cloud-upload-outlined' }"
            showClear
            @change="updateAvatar"
            @clear="clearAvatar"
            width="150"
          />
        </div>
      </ACol>
    </ARow>
    <div class="ml-30">
      <Button type="primary" @click="handleSubmit">
        <Icon icon="i-ant-design:check-outlined" /> {{ t('sys.account.updateBtn') }}
      </Button>
    </div>
  </CollapseContainer>
</template>
<script lang="ts" setup>
  import { computed, onMounted, ref } from 'vue';
  import { Button, Row, Col } from 'antdv-next';
  import { useI18n } from '@jeesite/core/hooks/web/useI18n';
  import { useMessage } from '@jeesite/core/hooks/web/useMessage';
  import { Icon } from '@jeesite/core/components/Icon';
  import { BasicForm, FormSchema, useForm } from '@jeesite/core/components/Form';
  import { CollapseContainer } from '@jeesite/core/components/Container';
  import { CropperAvatar } from '@jeesite/core/components/Cropper';
  import { useUserStore } from '@jeesite/core/store/modules/user';
  import { infoSaveBase } from '@jeesite/core/api/sys/user';
  import { userInfoApi } from '@jeesite/core/api/sys';
  import { useGlobSetting } from '@jeesite/core/hooks/setting';
  // import { uploadApi } from '@jeesite/core/api/sys/upload';

  const { t } = useI18n();
  const { showMessage } = useMessage();
  const { ctxPath } = useGlobSetting();
  const avatarBase64 = ref<string>('');
  const avatarCleared = ref<boolean>(false);
  const userStore = useUserStore();
  const ARow = Row;
  const ACol = Col;

  const userInfoSchemas: FormSchema[] = [
    {
      field: 'userName',
      component: 'Input',
      label: t('sys.account.userName'),
      colProps: { span: 18 },
    },
    {
      field: 'email',
      component: 'Input',
      label: t('sys.account.email'),
      colProps: { span: 18 },
    },
    {
      field: 'mobile',
      component: 'Input',
      label: t('sys.account.mobile'),
      colProps: { span: 18 },
    },
    {
      field: 'phone',
      component: 'Input',
      label: t('sys.account.phone'),
      colProps: { span: 18 },
    },
    {
      field: 'sex',
      component: 'RadioGroup',
      label: t('sys.account.sex'),
      componentProps: {
        dictType: 'sys_user_sex',
      },
      colProps: { span: 18 },
    },
    {
      field: 'sign',
      component: 'InputTextArea',
      label: t('sys.account.sign'),
      colProps: { span: 18 },
    },
  ];

  const [register, { setFieldsValue, validate }] = useForm({
    labelWidth: 120,
    schemas: userInfoSchemas,
    showActionButtonGroup: false,
  });

  onMounted(async () => {
    const data = userStore.getUserInfo;
    // console.log(data);
    setFieldsValue(data);
  });

  // 默认头像：根据性别取 user1.jpg / user2.jpg
  function getDefaultAvatar(sex?: string | number) {
    return `${ctxPath}/static/images/user${sex || 1}.jpg`;
  }

  const defaultAvatar = computed(() => getDefaultAvatar(userStore.getUserInfo?.sex));

  const avatar = computed(() => {
    if (avatarCleared.value) {
      return defaultAvatar.value;
    }
    const avatarUrl = userStore.getUserInfo?.avatarUrl;
    return avatarUrl || defaultAvatar.value;
  });

  function updateAvatar(source: string) {
    avatarBase64.value = source;
    avatarCleared.value = false;
  }

  // 清除头像，提交时由服务端按 EMPTY 清空
  function clearAvatar() {
    avatarBase64.value = 'EMPTY';
    avatarCleared.value = true;
  }

  async function handleSubmit() {
    try {
      const data = await validate();
      if (avatarBase64.value != '') {
        data.avatarBase64 = avatarBase64.value;
      }
      // console.log('submit', data);
      const res = await infoSaveBase(data);
      const userInfoRes = await userInfoApi();
      const user = userInfoRes.user;
      if (avatarBase64.value === 'EMPTY') {
        user.avatarUrl = getDefaultAvatar(user.sex);
      } else if (avatarBase64.value != '') {
        user.avatarUrl = avatarBase64.value;
      } else if (!user.avatarUrl) {
        // 未设置头像时，按最新性别显示默认头像
        user.avatarUrl = getDefaultAvatar(user.sex);
      }
      avatarBase64.value = '';
      avatarCleared.value = false;
      userStore.setUserInfo(userInfoRes);
      showMessage(res.message);
    } catch (error: any) {
      if (error && error.errorFields) {
        showMessage(error.message || t('common.validateError'));
      }
      console.log('error', error);
    }
  }
</script>
<style lang="less">
  .change-avatar {
    img {
      display: block;
      margin-bottom: 15px;
      border-radius: 50%;
    }
  }
</style>
