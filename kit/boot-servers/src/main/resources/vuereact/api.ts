import axios from 'axios';

// 백엔드 주소. 프로젝트에 이미 공통 axios 가 있으면 그 파일을 쓴다
const api = axios.create({ baseURL: '/api', timeout: 30000 });

export default api;
